package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.ArrayList;
import java.util.HashSet;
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
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.dimension.NetherPortal;

/** Resolves a real portal around an already scaled logical address in its selected destination frame. */
final class NetherPortalExit {
    private static final int LOCAL_Y_SEARCH = 16;
    // Vanilla only considers nearby candidate columns. Include room for the frame and its apron.
    private static final int FALLBACK_HALO = 20;
    private static final ChunkTicketType<UUID> PREPARE = ChunkTicketType.create("unbound_portal_prepare", UUID::compareTo);

    private NetherPortalExit() { }

    record Arrival(GameplayPosition address, TeleportTarget nativeTarget) { }

    static CompletableFuture<Arrival> find(ServerWorld world, FrameState frame, GameplayPosition address,
            Entity entity, Direction.Axis axis, Vec3d offset, Vec3d velocity, float yaw, float pitch, Runnable requireSource) {
        requireFrame(world, frame);
        var block = address.projectBlock(frame.origin(), frame.verticalOrigin());
        var mappedBlock = new BlockPos(block.x(), block.y(), block.z());
        var projected = frame.project(address);
        var mapped = new Vec3d(projected.x(), projected.y(), projected.z());
        var forcer = world.getPortalForcer();
        var linked = forcer.getPortalRect(mappedBlock, world.getRegistryKey().equals(PortalTravel.NETHER), world.getWorldBorder());
        boolean mayCreate = entity instanceof ServerPlayerEntity;
        if (linked.isPresent() && (!mayCreate || nearMappedHeight(linked.get(), mappedBlock.getY())))
            return CompletableFuture.completedFuture(arrive(world, frame, address, mapped, linked.get(), entity, axis, offset, velocity, yaw, pitch));
        if (!mayCreate)
            return CompletableFuture.failedFuture(new IllegalStateException("No destination portal could be found."));

        Direction along = Direction.from(axis, Direction.AxisDirection.POSITIVE);
        Direction across = along.rotateYClockwise();
        double alongPosition = axis.choose(mapped.x, mapped.y, mapped.z);
        int alongBlock = axis.choose(mappedBlock.getX(), mappedBlock.getY(), mappedBlock.getZ());
        double halfWidth = entity.getDimensions(entity.getPose()).width / 2.0;
        BlockPos lower = alongPosition - alongBlock < halfWidth ? mappedBlock.offset(along.getOpposite()) : mappedBlock;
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
        requireFrame(world, frame);
        var chunks = world.getChunkManager();
        var ready = new ArrayList<CompletableFuture<?>>(positions.size());
        try {
            for (var pos : positions) {
                chunks.addTicket(PREPARE, pos, 0, owner);
                ready.add(chunks.getChunkFutureSyncOnMainThread(pos.x, pos.z, ChunkStatus.FULL, true)
                        .thenAccept(chunk -> chunk.left().orElseThrow(() -> new IllegalStateException("Portal footprint unloaded"))));
            }
        } catch (RuntimeException failure) {
            for (var pos : positions) chunks.removeTicket(PREPARE, pos, 0, owner);
            throw failure;
        }
        return CompletableFuture.allOf(ready.toArray(CompletableFuture[]::new))
                .thenApplyAsync(ignored -> {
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
            if (hasClearance(world, lower.up(distance), along, across))
                return Optional.of(build(world, lower.up(distance), along, across));
            if (distance > 0 && hasClearance(world, lower.down(distance), along, across))
                return Optional.of(build(world, lower.down(distance), along, across));
        }
        return Optional.empty();
    }

    private static boolean hasClearance(ServerWorld world, BlockPos lower, Direction along, Direction across) {
        if (lower.getY() <= world.getBottomY() || lower.getY() + 3 >= world.getTopY()) return false;
        for (int normal = -1; normal <= 1; normal++) for (int width = -1; width <= 2; width++) for (int y = -1; y <= 3; y++) {
            var pos = lower.offset(along, width).offset(across, normal).up(y);
            if (!world.getWorldBorder().contains(pos)) return false;
            var state = world.getBlockState(pos);
            if (y == -1 && state.isOf(Blocks.OBSIDIAN)) continue;
            if (!state.isReplaceable() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) return false;
        }
        return true;
    }

    private static BlockLocating.Rectangle build(ServerWorld world, BlockPos lower, Direction along, Direction across) {
        var obsidian = Blocks.OBSIDIAN.getDefaultState();
        for (int width = 0; width < 2; width++) for (int normal = -1; normal <= 1; normal++)
            world.setBlockState(lower.offset(along, width).offset(across, normal).down(), obsidian, Block.NOTIFY_ALL);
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
