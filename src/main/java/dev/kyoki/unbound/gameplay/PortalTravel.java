package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.PortalScaling;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.BlockLocating;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.World;
import net.minecraft.world.dimension.NetherPortal;

/** Portal routing captures exact source addresses before any asynchronous destination-window work. */
public final class PortalTravel {
    public static final RegistryKey<World> OVERWORLD = key("overworld"), NETHER = key("the_nether"), END = key("the_end");
    private static final Set<UUID> PENDING = new HashSet<>();
    private record NativeTransfer(Entity entity,TeleportTarget target) { }
    private static final ThreadLocal<NativeTransfer> NATIVE = new ThreadLocal<>();
    private PortalTravel() { }
    public static void reset() { PENDING.clear(); NATIVE.remove(); }
    private static RegistryKey<World> key(String path) { return RegistryKey.of(RegistryKeys.WORLD,new Identifier("unbound",path)); }

    /** True means the native synchronous transfer was replaced with a logical transfer. */
    public static boolean intercept(Entity entity,ServerWorld requested) {
        if (LogicalEndReturn.nativeBeginning(entity)) return false;
        NativeTransfer nativeTransfer = NATIVE.get();
        if (nativeTransfer != null && nativeTransfer.entity() == entity) return false;
        // The bundled portal graph assumes its own endpoints and scales. A foreign
        // generator alone does not specify a portal graph.
        if (!(entity.getWorld() instanceof ServerWorld source) || !RebaseEngine.isUnbound(source)) return false;
        RegistryKey<World> from = source.getRegistryKey(), request = requested.getRegistryKey();
        boolean netherPair = from == World.OVERWORLD && request == World.NETHER
                || from == World.NETHER && request == World.OVERWORLD;
        boolean endPair = from == World.OVERWORLD && request == World.END
                || from == World.END && request == World.OVERWORLD;
        boolean primaryPair = netherPair || endPair;
        RegistryKey<World> destination;
        if (primaryPair) {
            if (requested != source.getServer().getWorld(request) || !RebaseEngine.isUnbound(requested)) {
                fail(entity, "The corresponding native portal world has no logical frame.");
                return true;
            }
            if (netherPair) {
                var surface = from == World.OVERWORLD ? source : requested;
                var nether = from == World.NETHER ? source : requested;
                if (surface.getDimension().coordinateScale() * 8 != nether.getDimension().coordinateScale()) {
                    fail(entity, "The native dimension scales require a different exact portal mapping.");
                    return true;
                }
            }
            destination = request;
        } else if (request.equals(World.NETHER)) destination = from.equals(NETHER) ? OVERWORLD : NETHER;
        else if (request.equals(World.END)) destination = from.equals(END) ? OVERWORLD : END;
        else if (request.equals(World.OVERWORLD)) destination = OVERWORLD;
        else if (request.equals(OVERWORLD) || request.equals(NETHER) || request.equals(END)) destination = request;
        else return false;
        if (!primaryPair && !RebaseEngine.legacyDimension(from)) {
            fail(entity, "No exact portal mapping from " + from.getValue() + " to " + request.getValue());
            return true;
        }
        if (!PENDING.add(entity.getUuid())) return true;
        ServerWorld world = source.getServer().getWorld(destination);
        if (world == null) { fail(entity,"The logical destination dimension is missing."); return true; }
        FrameState frame = RebaseEngine.of(source.getServer()).frameOf(source).state();
        GameplayPosition at = entity instanceof ServerPlayerEntity player
                ? PlayerPositionAuthority.capture(player, frame) : frame.capture(entity.getX(), entity.getY(), entity.getZ());
        GameplayPosition priorEntry = entity instanceof ServerPlayerEntity player ? GameplayAnchors.travel(player).netherEntry() : null;
        boolean enteringEnd = LogicalDimensionPredicates.matches(World.END, destination);
        boolean leavingEnd = LogicalDimensionPredicates.matches(World.END, from);
        GameplayPosition target;
        GameplayAnchors.Anchor endReturn = null;
        if (enteringEnd) target = GameplayPosition.blocks(new SpaceId(destination.getValue().toString()),BigInteger.valueOf(100),BigInteger.valueOf(49),BigInteger.ZERO);
        else if (leavingEnd) {
            GameplayAnchors.Anchor home = entity instanceof ServerPlayerEntity player ? GameplayAnchors.home(player) : null;
            endReturn = home == null ? GameplayAnchors.worldSpawn(world) : home;
            target = endReturn.position();
            ServerWorld homeWorld = source.getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD,new Identifier(target.space().value())));
            if (homeWorld != null) world = homeWorld;
        } else target = LogicalDimensionPredicates.matches(World.NETHER, destination)
                ? PortalScaling.toNether(at,new SpaceId(destination.getValue().toString()))
                : PortalScaling.toOverworld(at,new SpaceId(destination.getValue().toString()));
        if (leavingEnd && entity instanceof ServerPlayerEntity player) {
            LogicalEndReturn.begin(player);
            return true;
        }
        Vec3d velocity = entity.getVelocity(); float yaw = entity.getYaw(), pitch = entity.getPitch();
        BlockPos portalPos = entity.getBlockPos();
        BlockState sourceState = source.getBlockState(portalPos);
        Direction.Axis axis = sourceState.getOrEmpty(Properties.HORIZONTAL_AXIS).orElse(Direction.Axis.X);
        Vec3d offset = new Vec3d(0.5,0,0);
        if (sourceState.isOf(Blocks.NETHER_PORTAL)) {
            BlockLocating.Rectangle rectangle = BlockLocating.getLargestRectangle(portalPos,axis,21,Direction.Axis.Y,21,p -> source.getBlockState(p).equals(sourceState));
            offset = NetherPortal.entityPosInPortal(rectangle,axis,entity.getPos(),entity.getDimensions(entity.getPose()));
        }
        final ServerWorld destinationWorld = world;
        final GameplayPosition logicalTarget = target;
        final Vec3d portalOffset = offset;
        MinecraftServer server = source.getServer();
        RebaseEngine engine = RebaseEngine.of(server);
        Runnable requireSource = () -> {
            if (entity.isRemoved() || entity.getWorld() != source || engine.busy(source)
                    || engine.frameOf(source).state() != frame)
                throw new IllegalStateException("The source frame changed while the portal exit was prepared.");
        };
        CompletableFuture.completedFuture(logicalTarget)
                .thenComposeAsync(address -> {
                    requireSource.run();
                    return TeleportService.prepareWindow(destinationWorld, address);
                }, server).thenComposeAsync(result -> {
            if (!result.ok()) throw new IllegalStateException(result.message());
            requireSource.run();
            FrameState selected = engine.frameOf(destinationWorld).state();
            if (!enteringEnd && !leavingEnd)
                return NetherPortalExit.find(destinationWorld, selected, logicalTarget, entity, axis, portalOffset,
                        velocity, yaw, pitch, requireSource).thenApply(arrival -> new Exit(selected, arrival));

            PhysicalPosition physical = selected.project(logicalTarget);
            Vec3d position = new Vec3d(physical.x(), physical.y(), physical.z());
            // Native Entity.moveToWorld builds its own platform for World.END. Player
            // travel uses the exact teleport path and needs the platform here.
            if (enteringEnd && (destination != World.END || entity instanceof ServerPlayerEntity))
                makeEndPlatform(destinationWorld, BlockPos.ofFloored(position));
            var arrival = new TeleportTarget(position, Vec3d.ZERO, enteringEnd ? 90 : yaw, enteringEnd ? 0 : pitch);
            return CompletableFuture.completedFuture(new Exit(selected, new NetherPortalExit.Arrival(logicalTarget, arrival)));
        }, server).whenCompleteAsync((exit, failure) -> {
            if (failure != null) { fail(entity, reason(failure)); return; }
            try {
                requireSource.run();
                if (engine.busy(destinationWorld) || engine.frameOf(destinationWorld).state() != exit.frame())
                    throw new IllegalStateException("The destination frame changed before portal arrival.");
                exit.arrival().recheck(destinationWorld, entity);
                transfer(entity, destinationWorld, at, priorEntry, exit);
            } catch (RuntimeException unavailable) {
                fail(entity, reason(unavailable));
            }
        }, server);
        return true;
    }

    private record Exit(FrameState frame, NetherPortalExit.Arrival arrival) { }

    private static void transfer(Entity entity, ServerWorld destination, GameplayPosition source,
            GameplayPosition priorEntry, Exit exit) {
        TeleportTarget target = exit.arrival().nativeTarget();
        if (entity instanceof ServerPlayerEntity player) {
            TeleportService.teleport(player, exit.arrival().address(), source, priorEntry, target.yaw, target.pitch)
                    .whenCompleteAsync((arrived, failure) -> {
                        if (failure != null || !arrived.ok()) {
                            fail(entity, failure == null ? arrived.message() : reason(failure));
                            return;
                        }
                        player.setVelocity(target.velocity);
                        player.fallDistance = 0;
                        player.resetPortalCooldown();
                        PENDING.remove(entity.getUuid());
                    }, destination.getServer());
        } else {
            NATIVE.set(new NativeTransfer(entity, target));
            try { entity.moveToWorld(destination); } finally { NATIVE.remove(); }
            PENDING.remove(entity.getUuid());
        }
    }

    private static String reason(Throwable failure) {
        if (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        return failure.getMessage() == null ? failure.toString() : failure.getMessage();
    }

    public static TeleportTarget nativeTarget(Entity entity) {
        NativeTransfer transfer = NATIVE.get();
        return transfer != null && transfer.entity() == entity ? transfer.target() : null;
    }
    static void endReturnFinished(ServerPlayerEntity player) { PENDING.remove(player.getUuid()); }
    private static void fail(Entity entity,String message) {
        PENDING.remove(entity.getUuid());
        Unbound.LOGGER.warn("UNBOUND portal transfer for {}: {}",entity.getUuid(),message);
        if (entity instanceof ServerPlayerEntity player) player.sendMessage(Text.literal("Portal travel: " + message));
    }
    private static void makeEndPlatform(ServerWorld world,BlockPos center) {
        for (int x=-2;x<=2;x++) for(int z=-2;z<=2;z++) for(int y=-1;y<3;y++)
            world.setBlockState(center.add(x,y,z),(y == -1 ? Blocks.OBSIDIAN : Blocks.AIR).getDefaultState());
    }
}
