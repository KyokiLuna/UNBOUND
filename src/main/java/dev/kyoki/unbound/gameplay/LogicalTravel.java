package dev.kyoki.unbound.gameplay;

import com.google.gson.JsonObject;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.UUID;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** One genuine completed journey owns criteria and the exact remembered Overworld entry. */
public final class LogicalTravel {
    private static final ThreadLocal<Integer> PLACEMENT = ThreadLocal.withInitial(() -> 0);
    private LogicalTravel() { }
    public record Journey(UUID id, GameplayPosition source, GameplayPosition target, Float yaw, Float pitch, GameplayPosition priorNetherEntry) {
        public Journey {
            java.util.Objects.requireNonNull(id); java.util.Objects.requireNonNull(target);
            if ((yaw == null) != (pitch == null) || yaw != null && (!Float.isFinite(yaw) || !Float.isFinite(pitch)))
                throw new IllegalArgumentException("Invalid saved native travel orientation");
        }
        public Journey(UUID id, GameplayPosition source, GameplayPosition target) { this(id, source, target, null, null, null); }
        public Journey(UUID id, GameplayPosition source, GameplayPosition target, Float yaw, Float pitch) { this(id, source, target, yaw, pitch, null); }
    }
    public record State(GameplayPosition netherEntry, UUID completed) { }

    public static Journey capture(ServerPlayerEntity player, GameplayPosition target) {
        return new Journey(UUID.randomUUID(), player.getWorld().getRegistryKey().equals(RebaseEngine.LIMBO) ? null : position(player), target,
                player.getYaw(), player.getPitch(), GameplayAnchors.travel(player).netherEntry());
    }
    public static GameplayPosition position(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        var frame = RebaseEngine.of(world.getServer()).frameOf(world);
        if (frame != null) return PlayerPositionAuthority.capture(player, frame.state());
        return FrameState.zero(new SpaceId(world.getRegistryKey().getValue().toString())).capture(player.getX(), player.getY(), player.getZ());
    }
    public static void placement(Runnable action) {
        int previous = PLACEMENT.get(); PLACEMENT.set(previous + 1);
        try { action.run(); } finally { PLACEMENT.set(previous); }
    }
    public static boolean suppressNative(ServerPlayerEntity player, ServerWorld origin) {
        return origin.getRegistryKey().equals(RebaseEngine.LIMBO) || player.getWorld().getRegistryKey().equals(RebaseEngine.LIMBO)
                || RebaseEngine.isUnbound(origin) || RebaseEngine.isUnbound(player.getWorld());
    }
    /** Native teleport replaces the client player without copying creative flight.
     * Restore only existing flight, after respawn and before the first position packet. */
    public static void syncFlight(ServerPlayerEntity player, ServerWorld destination) {
        if (player.getAbilities().flying && player.getAbilities().allowFlying && suppressNative(player, destination))
            player.sendAbilitiesUpdate();
    }
    public static Journey nativeBeginning(ServerPlayerEntity player, ServerWorld destination, double x, double y, double z) {
        var from = player.getWorld().getRegistryKey(); var to = destination.getRegistryKey();
        if (PLACEMENT.get() != 0 || from.equals(RebaseEngine.LIMBO) || to.equals(RebaseEngine.LIMBO)
                || from.equals(to) || !RebaseEngine.isUnbound(player.getWorld()) && !RebaseEngine.isUnbound(destination)) return null;
        var live = RebaseEngine.of(destination.getServer()).frameOf(destination);
        var frame = live == null ? FrameState.zero(new SpaceId(to.getValue().toString())) : live.state();
        return capture(player, frame.capture(x, y, z));
    }
    public static GameplayPosition nativeMoveBeginning(ServerPlayerEntity player, ServerWorld destination) {
        var from = player.getWorld().getRegistryKey(); var to = destination.getRegistryKey();
        if (PLACEMENT.get() != 0 || from.equals(to) || from.equals(RebaseEngine.LIMBO) || to.equals(RebaseEngine.LIMBO)
                || !RebaseEngine.isUnbound(player.getWorld()) && !RebaseEngine.isUnbound(destination)) return null;
        return position(player);
    }
    public static void nativeMoveCompleted(ServerPlayerEntity player, ServerWorld destination, GameplayPosition source) {
        if (source != null && player.getServerWorld() == destination)
            apply(player, new Journey(UUID.randomUUID(), source, position(player), null, null, GameplayAnchors.travel(player).netherEntry()));
    }
    public static void nativeCompleted(ServerPlayerEntity player, Journey journey) {
        if (journey != null && player.getWorld().getRegistryKey().equals(key(journey.target()))) apply(player, journey);
    }

    /** Caller restores this snapshot only if its native player save failed before becoming durable. */
    public static State apply(ServerPlayerEntity player, Journey journey) {
        return apply(player, journey, false);
    }
    /** A pending record can outlive player-NBT save but precede advancement save; native grants are idempotent. */
    public static State apply(ServerPlayerEntity player, Journey journey, boolean replay) {
        State previous = GameplayAnchors.travel(player);
        if (journey == null || journey.source() == null || !replay && journey.id().equals(previous.completed())) return previous;
        var from = key(journey.source()); var to = key(journey.target());
        if (from.equals(RebaseEngine.LIMBO) || to.equals(RebaseEngine.LIMBO)) return previous;
        var priorEntry = journey.priorNetherEntry() != null ? journey.priorNetherEntry() : previous.netherEntry();
        var entry = nextEntry(priorEntry, journey.source(), journey.target());
        if (!sameDimension(from, to)) {
            Criteria.CHANGED_DIMENSION.trigger(player, from, to);
            if (LogicalDimensionPredicates.matches(World.NETHER, from) && LogicalDimensionPredicates.matches(World.OVERWORLD, to)
                    && priorEntry != null && sameDimension(key(priorEntry), to))
                LogicalTravelCriteria.trigger(Criteria.NETHER_TRAVEL, player, priorEntry, position(player));
        }
        GameplayAnchors.travel(player, new State(entry, journey.id()));
        return previous;
    }
    static GameplayPosition nextEntry(GameplayPosition previous, GameplayPosition source, GameplayPosition target) {
        if (source == null) return previous;
        var from = key(source); var to = key(target);
        if (from.equals(RebaseEngine.LIMBO) || to.equals(RebaseEngine.LIMBO) || from.equals(to)) return previous;
        if (LogicalDimensionPredicates.matches(World.NETHER, to))
            return LogicalDimensionPredicates.matches(World.OVERWORLD, from) ? source : previous;
        return null;
    }
    private static boolean sameDimension(RegistryKey<World> first, RegistryKey<World> second) {
        return first.equals(second) || LogicalDimensionPredicates.matches(World.OVERWORLD, first) && LogicalDimensionPredicates.matches(World.OVERWORLD, second)
                || LogicalDimensionPredicates.matches(World.NETHER, first) && LogicalDimensionPredicates.matches(World.NETHER, second)
                || LogicalDimensionPredicates.matches(World.END, first) && LogicalDimensionPredicates.matches(World.END, second);
    }
    public static JsonObject pending(MinecraftServer server, Journey journey) {
        var saved = new JsonObject(); saved.addProperty("format", 3); saved.addProperty("journey", journey.id().toString());
        saved.add("target", address(server, journey.target()));
        if (journey.source() != null) saved.add("source", address(server, journey.source()));
        if (journey.priorNetherEntry() != null) saved.add("nether_entry", address(server, journey.priorNetherEntry()));
        if (journey.yaw() != null && journey.pitch() != null) {
            saved.addProperty("yaw", journey.yaw()); saved.addProperty("pitch", journey.pitch());
        }
        return saved;
    }
    public static Journey pending(MinecraftServer server, JsonObject saved) {
        if (!saved.has("format") || saved.get("format").getAsInt() != 3)
            return new Journey(UUID.randomUUID(), null, GameplayAddresses.decode(server, saved));
        return new Journey(UUID.fromString(saved.get("journey").getAsString()),
                saved.has("source") ? GameplayAddresses.decode(server, saved.getAsJsonObject("source")) : null,
                GameplayAddresses.decode(server, saved.getAsJsonObject("target")),
                saved.has("yaw") ? saved.get("yaw").getAsFloat() : null, saved.has("pitch") ? saved.get("pitch").getAsFloat() : null,
                saved.has("nether_entry") ? GameplayAddresses.decode(server, saved.getAsJsonObject("nether_entry")) : null);
    }
    private static RegistryKey<World> key(GameplayPosition position) { return RegistryKey.of(RegistryKeys.WORLD, new Identifier(position.space().value())); }
    private static JsonObject address(MinecraftServer server, GameplayPosition position) {
        return server == null ? GameplayAddresses.encode(position) : GameplayAddresses.encode(server, position);
    }
}
