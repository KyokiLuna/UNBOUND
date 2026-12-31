package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.LogicalProximity;
import java.util.Optional;
import net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Position;
import net.minecraft.world.World;

/** Native spawn views never replace the exact logical destination used by respawn and compasses. */
public final class LogicalWorldSpawn {
    private LogicalWorldSpawn() { }

    /** The bounded placeholder is for native player construction/world-info packets, never logical travel. */
    public record NativeView(BlockPos position, float angle, boolean exact) { }

    /** One derived view per resident frame and spawn anchor. Empty is also a valid projection result. */
    record Projection(FrameState frame, GameplayAnchors.Anchor anchor, Optional<BlockPos> position) { }

    public static boolean handles(World world) {
        return world instanceof ServerWorld server && server.getServer() != null
                && RebaseEngine.isUnbound(world)
                && RebaseEngine.of(server.getServer()).frameOf(server) != null;
    }

    /** Vanilla writes the initial spawn directly to level properties, bypassing ServerWorld.setSpawnPos. */
    public static void initialized(ServerWorld world) {
        if (!handles(world)) return;
        var properties = world.getLevelProperties();
        GameplayAnchors.worldSpawnChanged(world, new BlockPos(properties.getSpawnX(), properties.getSpawnY(),
                properties.getSpawnZ()), properties.getSpawnAngle());
    }

    /** Keep the full native preparation workload. Its permanent ticket cannot follow a logical frame. */
    public static <T> Runnable releaseAfterPreparation(ServerWorld world, ServerChunkManager manager,
            ChunkTicketType<T> type, ChunkPos pos, int radius, T key) {
        if (type != ChunkTicketType.START || manager != world.getChunkManager() || !handles(world)) return null;
        return () -> manager.removeTicket(type, pos, radius, key);
    }

    public static NativeView view(ServerWorld world) {
        var projection = projection(world);
        if (projection.position().isPresent()) {
            return new NativeView(projection.position().get(), projection.anchor().angle(), true);
        }
        var properties = world.getLevelProperties();
        var fallback = new BlockPos(properties.getSpawnX(), properties.getSpawnY(), properties.getSpawnZ());
        // Logical worlds deliberately have no START tickets. A distant logical spawn must neither
        // pin terrain nor force a remote frame change while vanilla constructs a player object.
        return fallback(projection.anchor(), fallback, world.getBottomY(), world.getTopY());
    }

    public static Optional<BlockPos> projected(ServerWorld world) {
        if (!handles(world)) return Optional.empty();
        return projection(world).position();
    }

    /** Natural spawning must not apply its exclusion radius around an unrelated native placeholder. */
    public static boolean isNear(ServerWorld world, Position position, double distance) {
        var projection = projection(world);
        if (projection.position().isPresent()) return projection.position().get().isWithinDistance(position, distance);
        return LogicalProximity.withinBlockCenter(projection.anchor().position(),
                projection.frame().origin(), projection.frame().verticalOrigin(),
                position.getX(), position.getY(), position.getZ(), distance);
    }

    private static Projection projection(ServerWorld world) {
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        var spawn = GameplayAnchors.spawnState(world);
        var existing = spawn.projection;
        if (existing != null && existing.frame() == frame && existing.anchor() == spawn.anchor) return existing;
        var projected = new Projection(frame, spawn.anchor, project(frame, spawn.anchor, world.getBottomY(), world.getTopY()));
        spawn.projection = projected;
        return projected;
    }

    public static boolean set(ServerWorld world, BlockPos position, float angle) {
        if (!handles(world)) return false;
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        set(world, new GameplayAnchors.Anchor(frame.capture(position.getX(), position.getY(), position.getZ()), angle, true));
        return true;
    }

    /** Exact commands/restoration can change spawn without first moving the active native frame. */
    public static void set(ServerWorld world, GameplayAnchors.Anchor anchor) {
        if (!handles(world) || !anchor.position().space().value().equals(world.getRegistryKey().getValue().toString()))
            throw new IllegalArgumentException("Logical spawn belongs to another world or an unopened frame");
        if (anchor.position().x().fraction().signum() != 0 || anchor.position().y().fraction().signum() != 0
                || anchor.position().z().fraction().signum() != 0)
            throw new IllegalArgumentException("World spawn must identify an exact logical block");
        GameplayAnchors.worldSpawnChanged(world, anchor);
        publish(world);
    }

    /** Also available to the frame transaction after its ordered client frame notification. */
    public static void publish(ServerWorld world) {
        NativeView view = view(world);
        var packet = new PlayerSpawnPositionS2CPacket(view.position(), view.angle());
        for (var player : world.getPlayers())
            if (player.getServerWorld() == world && player.networkHandler != null) player.networkHandler.sendPacket(packet);
    }

    static NativeView view(FrameState frame, GameplayAnchors.Anchor anchor, BlockPos fallback, int bottom, int top) {
        var exact = project(frame, anchor, bottom, top);
        if (exact.isPresent()) return new NativeView(exact.get(), anchor.angle(), true);
        return fallback(anchor, fallback, bottom, top);
    }

    private static NativeView fallback(GameplayAnchors.Anchor anchor, BlockPos fallback, int bottom, int top) {
        int limit = PhysicalPosition.HORIZONTAL_LIMIT;
        // These are already primitive native properties, not logical axes. Keep the constructor's
        // explicitly inexact placeholder inside the packet/build envelope even for old properties.
        var bounded = new BlockPos(Math.max(-limit + 1, Math.min(limit - 1, fallback.getX())),
                Math.max(bottom, Math.min(top - 1, fallback.getY())), Math.max(-limit + 1, Math.min(limit - 1, fallback.getZ())));
        return new NativeView(bounded, anchor.angle(), false);
    }

    static Optional<BlockPos> project(FrameState frame, GameplayAnchors.Anchor anchor, int bottom, int top) {
        if (frame == null || !frame.space().equals(anchor.position().space())) return Optional.empty();
        try {
            var local = frame.project(anchor.position());
            var position = BlockPos.ofFloored(local.x(), local.y(), local.z());
            return position.getY() >= bottom && position.getY() < top ? Optional.of(position) : Optional.empty();
        } catch (IllegalArgumentException outside) { return Optional.empty(); }
    }
}
