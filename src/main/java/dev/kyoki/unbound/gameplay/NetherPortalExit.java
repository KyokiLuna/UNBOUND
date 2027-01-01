package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockLocating;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.dimension.NetherPortal;

/** Resolves a real portal around an already scaled logical address in its selected destination frame. */
final class NetherPortalExit {
    private static final int LOCAL_Y_SEARCH = 16;
    // Vanilla only considers nearby candidate columns. Include room for the frame and its apron.
    private static final int FALLBACK_HALO = 20;
    private static final ChunkTicketType<UUID> PREPARE = ChunkTicketType.create("unbound_portal_prepare", UUID::compareTo);

    private NetherPortalExit() { }

    record Arrival(GameplayPosition address, TeleportTarget nativeTarget, Direction.Axis safetyAxis, long checkedAt) {
        Arrival(GameplayPosition address, TeleportTarget nativeTarget) { this(address, nativeTarget, null, 0); }

        void recheck(ServerWorld world, Entity entity) {
            if (safetyAxis != null && (!world.getBlockState(BlockPos.ofFloored(nativeTarget.position)).isOf(Blocks.NETHER_PORTAL)
                    || world.getTime() != checkedAt && !NetherArrivalSafety.usable(world, entity, nativeTarget.position, safetyAxis, false)))
                throw new IllegalStateException("The Nether portal exit became unsafe before arrival.");
        }
    }

    static CompletableFuture<Arrival> find(ServerWorld world, FrameState frame, GameplayPosition address,
            Entity entity, Direction.Axis axis, Vec3d offset, Vec3d velocity, float yaw, float pitch, Runnable requireSource) {
        requireFrame(world, frame);
        var projected = frame.project(address);
        var mapped = new Vec3d(projected.x(), projected.y(), projected.z());
        var mappedBlock = BlockPos.ofFloored(mapped);
        boolean nether = LogicalDimensionPredicates.matches(net.minecraft.world.World.NETHER, world.getRegistryKey());
        Runnable fence = () -> {
            requireFrame(world, frame);
            requireSource.run();
        };
        return PortalPreload.prepare(world, mappedBlock, nether, fence).thenComposeAsync(ignored -> {
            fence.run();
            return findReady(world, frame, address, entity, axis, offset, velocity, yaw, pitch, requireSource,
                    mapped, mappedBlock, nether);
        }, world.getServer());
    }

    private static CompletableFuture<Arrival> findReady(ServerWorld world, FrameState frame, GameplayPosition address,
            Entity entity, Direction.Axis axis, Vec3d offset, Vec3d velocity, float yaw, float pitch, Runnable requireSource,
            Vec3d mapped, BlockPos mappedBlock, boolean nether) {
        var forcer = world.getPortalForcer();
        var linked = forcer.getPortalRect(mappedBlock, nether, world.getWorldBorder());
        boolean mayCreate = entity instanceof ServerPlayerEntity;
        if (linked.isPresent() && (!mayCreate || !nether && nearMappedHeight(linked.get(), mappedBlock.getY())))
            return CompletableFuture.completedFuture(arrive(world, frame, address, mapped, linked.get(), entity, axis, offset, velocity, yaw, pitch));
        if (!mayCreate)
            return CompletableFuture.failedFuture(new IllegalStateException("No destination portal could be found."));

        Direction along = Direction.from(axis, Direction.AxisDirection.POSITIVE);
        Direction across = along.rotateYClockwise();
        double alongPosition = axis.choose(mapped.x, mapped.y, mapped.z);
        int alongBlock = axis.choose(mappedBlock.getX(), mappedBlock.getY(), mappedBlock.getZ());
        double halfWidth = entity.getDimensions(entity.getPose()).width / 2.0;
        BlockPos lower = alongPosition - alongBlock < halfWidth ? mappedBlock.offset(along.getOpposite()) : mappedBlock;
        if (nether)
            return new NetherSearch(world, frame, address, mapped, entity, along, across, offset, velocity, yaw, pitch,
                    requireSource).find(lower, linked);
        var footprint = new HashSet<ChunkPos>();
        for (int x : new int[]{-1, 2}) for (int z : new int[]{-1, 1})
            footprint.add(new ChunkPos(lower.offset(along, x).offset(across, z)));
        return withReadyChunks(world, frame, footprint, entity.getUuid(), () -> {
            requireSource.run();
            var preferred = createNearMappedColumn(world, lower, along, across);
            return preferred.map(portal -> created(world, frame, address, mapped, portal, entity, axis, offset, velocity, yaw, pitch));
        }).thenComposeAsync(preferred -> {
            if (preferred.isPresent()) return CompletableFuture.completedFuture(preferred.get());
            requireSource.run();
            requireFrame(world, frame);
            if (linked.isPresent() && world.getBlockState(linked.get().lowerLeft).isOf(Blocks.NETHER_PORTAL))
                return CompletableFuture.completedFuture(arrive(world, frame, address, mapped, linked.get(), entity, axis, offset, velocity, yaw, pitch));
            var min = new ChunkPos(mappedBlock.add(-FALLBACK_HALO, 0, -FALLBACK_HALO));
            var max = new ChunkPos(mappedBlock.add(FALLBACK_HALO, 0, FALLBACK_HALO));
            var halo = new HashSet<ChunkPos>();
            for (int x = min.x; x <= max.x; x++) for (int z = min.z; z <= max.z; z++) halo.add(new ChunkPos(x, z));
            return withReadyChunks(world, frame, halo, entity.getUuid(), () -> {
                requireSource.run();
                var portal = forcer.createPortal(mappedBlock, axis)
                        .orElseThrow(() -> new IllegalStateException("No destination portal could be created."));
                return created(world, frame, address, mapped, portal, entity, axis, offset, velocity, yaw, pitch);
            });
        }, world.getServer());
    }

    /** Select a dry linked portal or prepare a new supported exit without carving into a hazard. */
    private record NetherSearch(ServerWorld world, FrameState frame, GameplayPosition address, Vec3d mapped,
            Entity entity, Direction along, Direction across, Vec3d offset, Vec3d velocity,
            float yaw, float pitch, Runnable requireSource) {
        private static final int CREATE_RADIUS = 16;
        private static final int FALLBACK_Y_SEARCH = 32;
        // Body at a fractional edge, one step onto the apron, then the maximum nearby fluid range.
        private static final int SAFETY_PAD = NetherArrivalSafety.SPILL_REACH + 3;

        CompletableFuture<Arrival> find(BlockPos lower, Optional<BlockLocating.Rectangle> linked) {
            boolean linkedNear = linked.isPresent() && nearMappedHeight(linked.get(), lower.getY());
            var preferred = linkedNear ? linked(linked.get()) : CompletableFuture.completedFuture(Optional.<Arrival>empty());
            return preferred.thenComposeAsync(result -> {
                if (result.isPresent()) return CompletableFuture.completedFuture(result);
                return prepare(lower, lower, () -> column(lower, LOCAL_Y_SEARCH, 0));
            }, world.getServer()).thenComposeAsync(result -> {
                if (result.isPresent()) return CompletableFuture.completedFuture(result);
                return !linkedNear && linked.isPresent() ? linked(linked.get()) : CompletableFuture.completedFuture(result);
            }, world.getServer()).thenComposeAsync(result -> {
                if (result.isPresent()) return CompletableFuture.completedFuture(result.get());
                var min = lower.add(-CREATE_RADIUS, 0, -CREATE_RADIUS);
                var max = lower.add(CREATE_RADIUS, 0, CREATE_RADIUS);
                return withReadyChunksAsync(world, frame, chunkArea(min, max, SAFETY_PAD), entity.getUuid(),
                        () -> PortalSiteSearch.schedule(world, alternate(lower), this::prospective, () -> {
                            requireFrame(world, frame);
                            requireSource.run();
                        }));
            }, world.getServer());
        }

        private CompletableFuture<Optional<Arrival>> linked(BlockLocating.Rectangle rectangle) {
            var lower = rectangle.lowerLeft;
            var axis = world.getBlockState(lower).getOrEmpty(Properties.HORIZONTAL_AXIS);
            if (axis.isEmpty()) return CompletableFuture.completedFuture(Optional.empty());
            var far = lower.offset(axis.get(), rectangle.width - 1);
            return prepare(lower, far, () -> {
                if (!world.getBlockState(lower).isOf(Blocks.NETHER_PORTAL)) return Optional.empty();
                var target = arrive(world, frame, address, mapped, rectangle, entity, along.getAxis(), offset, velocity, yaw, pitch);
                var supported = safe(target, axis.get(), rectangle);
                if (supported.isPresent() || BlockPos.ofFloored(target.nativeTarget.position).getY() == lower.getY()) return supported;
                // A tall portal can link at upper interior blocks. Try its actual bottom, without losing safe mapped X/Z.
                var down = new Vec3d(target.nativeTarget.position.x, lower.getY(), target.nativeTarget.position.z);
                if (!inside(world, rectangle, down)) return Optional.empty();
                var at = frame.capture(down.x, down.y, down.z);
                var base = new TeleportTarget(down, target.nativeTarget.velocity, target.nativeTarget.yaw, target.nativeTarget.pitch);
                return safe(new Arrival(new GameplayPosition(address.space(), target.address.x(), at.y(), target.address.z()), base),
                        axis.get(), rectangle);
            });
        }

        private <T> CompletableFuture<T> prepare(BlockPos min, BlockPos max, java.util.function.Supplier<T> search) {
            return withReadyChunks(world, frame, chunkArea(min, max, SAFETY_PAD), entity.getUuid(), () -> {
                requireSource.run();
                return search.get();
            });
        }

        private Iterator<BlockPos> alternate(BlockPos lower) {
            var columns = new ArrayList<BlockPos>();
            columns.add(lower);
            for (int radius = 1; radius <= CREATE_RADIUS; radius++) {
                for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) == radius) columns.add(lower.add(x, 0, z));
                }
            }
            return columns.stream().flatMap(column -> java.util.stream.IntStream.rangeClosed(
                            column == lower ? 2 * LOCAL_Y_SEARCH + 1 : 0, 2 * FALLBACK_Y_SEARCH)
                    .map(step -> (step & 1) == 0 ? step / 2 : -(step + 1) / 2)
                    .mapToObj(column::up)).iterator();
        }

        private Optional<Arrival> column(BlockPos lower, int maxDistance, int startDistance) {
            for (int distance = startDistance; distance <= maxDistance; distance++) {
                var fit = prospective(lower.up(distance));
                if (fit.isPresent()) return fit;
                if (distance > 0) {
                    fit = prospective(lower.down(distance));
                    if (fit.isPresent()) return fit;
                }
            }
            return Optional.empty();
        }

        private Optional<Arrival> prospective(BlockPos lower) {
            // Check the candidate before writing anything. The installed apron supplies its dry stable floor.
            if (!hasClearance(world, lower, along, across, true)) return Optional.empty();
            var at = mapped.add(0, lower.getY() - BlockPos.ofFloored(mapped).getY(), 0);
            var atBlock = BlockPos.ofFloored(at);
            int width = along.getAxis().choose(atBlock.getX() - lower.getX(), 0, atBlock.getZ() - lower.getZ());
            int normal = across.getAxis().choose(atBlock.getX() - lower.getX(), 0, atBlock.getZ() - lower.getZ());
            if (width < 0 || width >= 2 || normal != 0 || !fitsAperture(at, lower)) at = Vec3d.ofBottomCenter(lower);
            if (!TeleportService.fitsPreparedWindow(world, at.x, at.y, at.z)
                    || !fitsAperture(at, lower)
                    || !NetherArrivalSafety.usable(world, entity, at, along.getAxis(), true)) return Optional.empty();
            var rectangle = build(world, lower, along, across, true);
            world.getChunkManager().addTicket(ChunkTicketType.PORTAL, new ChunkPos(lower), 3, lower);
            var nativeTarget = NetherPortal.getNetherTeleportTarget(world, rectangle, along.getAxis(), offset, entity, velocity, yaw, pitch);
            var target = new TeleportTarget(at, nativeTarget.velocity, nativeTarget.yaw, nativeTarget.pitch);
            var chosen = at.equals(mapped) ? address : frame.capture(at.x, at.y, at.z);
            if (!at.equals(mapped) && at.x == mapped.x && at.z == mapped.z)
                chosen = new GameplayPosition(address.space(), address.x(), chosen.y(), address.z());
            return Optional.of(new Arrival(chosen, target, along.getAxis(), world.getTime()));
        }

        private boolean fitsAperture(Vec3d at, BlockPos lower) {
            var box = entity.getDimensions(entity.getPose()).getBoxAt(at);
            var axis = along.getAxis();
            int start = axis.choose(lower.getX(), 0, lower.getZ());
            return axis.choose(box.minX, 0, box.minZ) >= start && axis.choose(box.maxX, 0, box.maxZ) <= start + 2
                    && box.maxY <= lower.getY() + 3;
        }

        private Optional<Arrival> safe(Arrival arrival, Direction.Axis axis, BlockLocating.Rectangle portal) {
            var at = arrival.nativeTarget.position;
            return inside(world, portal, at) && TeleportService.fitsPreparedWindow(world, at.x, at.y, at.z)
                    && NetherArrivalSafety.usable(world, entity, at, axis, false)
                    ? Optional.of(new Arrival(arrival.address, arrival.nativeTarget, axis, world.getTime())) : Optional.empty();
        }
    }

    private static Set<ChunkPos> chunkArea(BlockPos min, BlockPos max, int pad) {
        var first = new ChunkPos(min.add(-pad, 0, -pad));
        var last = new ChunkPos(max.add(pad, 0, pad));
        var positions = new HashSet<ChunkPos>();
        for (int x = first.x; x <= last.x; x++) for (int z = first.z; z <= last.z; z++) positions.add(new ChunkPos(x, z));
        return positions;
    }

    private static boolean nearMappedHeight(BlockLocating.Rectangle portal, int y) {
        int bottom = portal.lowerLeft.getY();
        return y >= bottom - LOCAL_Y_SEARCH && y < bottom + portal.height + LOCAL_Y_SEARCH;
    }

    private static Arrival created(ServerWorld world, FrameState frame, GameplayPosition address, Vec3d mapped,
            BlockLocating.Rectangle portal, Entity entity, Direction.Axis axis, Vec3d offset, Vec3d velocity, float yaw, float pitch) {
        var pos = portal.lowerLeft;
        world.getChunkManager().addTicket(ChunkTicketType.PORTAL, new ChunkPos(pos), 3, pos);
        return arrive(world, frame, address, mapped, portal, entity, axis, offset, velocity, yaw, pitch);
    }

    private static <T> CompletableFuture<T> withReadyChunks(ServerWorld world, FrameState frame, Set<ChunkPos> positions,
            UUID owner, java.util.function.Supplier<T> action) {
        return withReadyChunksAsync(world, frame, positions, owner, () -> CompletableFuture.completedFuture(action.get()));
    }

    private static <T> CompletableFuture<T> withReadyChunksAsync(ServerWorld world, FrameState frame, Set<ChunkPos> positions,
            UUID owner, java.util.function.Supplier<CompletableFuture<T>> action) {
        requireFrame(world, frame);
        var chunks = world.getChunkManager();
        var ready = new ArrayList<CompletableFuture<?>>(positions.size());
        try {
            for (var pos : positions) {
                chunks.addTicket(PREPARE, pos, 0, owner);
                ready.add(TravelChunkRequests.full(world, pos));
            }
        } catch (RuntimeException failure) {
            for (var pos : positions) chunks.removeTicket(PREPARE, pos, 0, owner);
            throw failure;
        }
        return CompletableFuture.allOf(ready.toArray(CompletableFuture[]::new))
                .thenComposeAsync(ignored -> {
                    requireFrame(world, frame);
                    return action.get();
                }, world.getServer())
                .whenCompleteAsync((arrival, failure) -> {
                    for (var pos : positions) chunks.removeTicket(PREPARE, pos, 0, owner);
                }, world.getServer());
    }

    private static Optional<BlockLocating.Rectangle> createNearMappedColumn(ServerWorld world, BlockPos lower,
            Direction along, Direction across) {
        for (int distance = 0; distance <= LOCAL_Y_SEARCH; distance++) {
            if (hasClearance(world, lower.up(distance), along, across, false))
                return Optional.of(build(world, lower.up(distance), along, across, false));
            if (distance > 0 && hasClearance(world, lower.down(distance), along, across, false))
                return Optional.of(build(world, lower.down(distance), along, across, false));
        }
        return Optional.empty();
    }

    private static boolean hasClearance(ServerWorld world, BlockPos lower, Direction along, Direction across, boolean nether) {
        if (lower.getY() <= world.getBottomY() || lower.getY() + 3 >= world.getTopY()) return false;
        // Most rejected fallback candidates are rock or lava in the aperture itself.
        if (!replaceable(world.getBlockState(lower)) || !replaceable(world.getBlockState(lower.offset(along)))) return false;
        for (int normal = -1; normal <= 1; normal++) for (int width = -1; width <= 2; width++) for (int y = -1; y <= 3; y++) {
            var pos = lower.offset(along, width).offset(across, normal).up(y);
            if (!world.getWorldBorder().contains(pos)) return false;
            var state = world.getBlockState(pos);
            if (y == -1 && state.isOf(Blocks.OBSIDIAN)) continue;
            if (nether && y == -1 && (normal == 0
                    ? state.isOf(Blocks.NETHERRACK) || state.isOf(Blocks.BASALT) || state.isOf(Blocks.BLACKSTONE) || state.isOf(Blocks.SOUL_SOIL)
                    : NetherArrivalSafety.stable(world, pos, state, Direction.UP))) continue;
            if (!replaceable(state)) return false;
        }
        return true;
    }

    private static boolean replaceable(net.minecraft.block.BlockState state) {
        return state.isReplaceable() && state.getFluidState().isEmpty() && !state.hasBlockEntity();
    }

    private static BlockLocating.Rectangle build(ServerWorld world, BlockPos lower, Direction along, Direction across, boolean nether) {
        var obsidian = Blocks.OBSIDIAN.getDefaultState();
        for (int width = 0; width < 2; width++) for (int normal = -1; normal <= 1; normal++) {
            var floor = lower.offset(along, width).offset(across, normal).down();
            if (normal == 0 || !nether || !NetherArrivalSafety.stable(world, floor, world.getBlockState(floor), Direction.UP))
                world.setBlockState(floor, obsidian, Block.NOTIFY_ALL);
        }
        for (int width = -1; width <= 2; width++) for (int y = -1; y <= 3; y++) {
            if (width == -1 || width == 2 || y == -1 || y == 3)
                world.setBlockState(lower.offset(along, width).up(y), obsidian, Block.NOTIFY_ALL);
        }
        for (int width = 0; width < 2; width++) for (int normal = -1; normal <= 1; normal++) for (int y = 0; y < 3; y++) {
            var pos = lower.offset(along, width).offset(across, normal).up(y);
            if (!world.getBlockState(pos).isAir()) world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        }
        NetherPortal.getNewPortal(world, lower, along.getAxis()).orElseThrow().createPortal();
        return new BlockLocating.Rectangle(lower, 2, 3);
    }

    private static Arrival arrive(ServerWorld world, FrameState frame, GameplayPosition address, Vec3d mapped,
            BlockLocating.Rectangle portal, Entity entity, Direction.Axis axis, Vec3d offset, Vec3d velocity, float yaw, float pitch) {
        var nativeTarget = NetherPortal.getNetherTeleportTarget(world, portal, axis, offset, entity, velocity, yaw, pitch);
        var dimensions = entity.getDimensions(entity.getPose());
        Vec3d preferred = mapped;
        if (inside(world, portal, preferred) && world.isSpaceEmpty(entity, dimensions.getBoxAt(preferred)))
            return new Arrival(address, new TeleportTarget(preferred, nativeTarget.velocity, nativeTarget.yaw, nativeTarget.pitch));
        preferred = new Vec3d(mapped.x, nativeTarget.position.y, mapped.z);
        if (inside(world, portal, preferred) && world.isSpaceEmpty(entity, dimensions.getBoxAt(preferred))) {
            var at = frame.capture(preferred.x, preferred.y, preferred.z);
            var adjusted = new GameplayPosition(address.space(), address.x(), at.y(), address.z());
            return new Arrival(adjusted, new TeleportTarget(preferred, nativeTarget.velocity, nativeTarget.yaw, nativeTarget.pitch));
        }
        var at = nativeTarget.position;
        return new Arrival(frame.capture(at.x, at.y, at.z), nativeTarget);
    }

    private static boolean inside(ServerWorld world, BlockLocating.Rectangle portal, Vec3d position) {
        var pos = BlockPos.ofFloored(position);
        var lower = portal.lowerLeft;
        var axis = world.getBlockState(lower).get(Properties.HORIZONTAL_AXIS);
        int width = axis.choose(pos.getX() - lower.getX(), 0, pos.getZ() - lower.getZ());
        int normal = axis == Direction.Axis.X ? pos.getZ() - lower.getZ() : pos.getX() - lower.getX();
        return normal == 0 && width >= 0 && width < portal.width
                && pos.getY() >= lower.getY() && pos.getY() < lower.getY() + portal.height
                && world.getBlockState(pos).isOf(Blocks.NETHER_PORTAL);
    }

    private static void requireFrame(ServerWorld world, FrameState frame) {
        var engine = RebaseEngine.of(world.getServer());
        if (engine.busy(world) || engine.frameOf(world).state() != frame)
            throw new IllegalStateException("The destination frame changed while preparing the portal.");
    }
}
