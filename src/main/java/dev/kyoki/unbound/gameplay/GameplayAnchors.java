package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameEvents;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

/** Logical identity for player homes and world spawns; native bed/anchor validation runs after the destination frame is ready. */
public final class GameplayAnchors {
    public static final String KEY = "unbound_gameplay";
    private static final Map<UUID, Data> PLAYERS = new HashMap<>();
    private static final Map<UUID, CompletableFuture<ServerPlayerEntity>> RESPAWNS = new HashMap<>();
    private static final ArrayDeque<Runnable> RESPAWN_STEPS = new ArrayDeque<>();
    private static final ThreadLocal<Boolean> NATIVE_RESPAWN = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> PROJECTING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<SaveReceipt> SAVING = new ThreadLocal<>();
    private static final RegistryKey<World> OVERWORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld"));

    public record Anchor(GameplayPosition position, float angle, boolean forced) { }
    private record SaveReceipt(ServerPlayerEntity player, UUID id) { }
    private static final class Data {
        GameplayPosition login;
        GameplayPosition lastSavedPosition;
        GameplayPosition lastDeath;
        Anchor home;
        LogicalTravel.State travel = new LogicalTravel.State(null, null);
    }
    private GameplayAnchors() { }

    public static void register() {
        LogicalEndReturn.register();
        ServerWorldEvents.LOAD.register((server, world) -> { if (RebaseEngine.isUnbound(world)) worldSpawn(world); });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (RESPAWN_STEPS.isEmpty()) return;
            var ready = new ArrayList<>(RESPAWN_STEPS);
            RESPAWN_STEPS.clear();
            ready.forEach(Runnable::run);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (var pending : new ArrayList<>(RESPAWNS.values())) pending.cancel(false);
            RESPAWN_STEPS.clear();
            PLAYERS.clear();
        });
    }

    public static GameplayPosition position(ServerWorld world, BlockPos physical) {
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        return frame.capture(physical.getX(), physical.getY(), physical.getZ());
    }

    public static void spawnChanged(ServerPlayerEntity player, RegistryKey<World> dimension, BlockPos pos, float angle, boolean forced) {
        if (PROJECTING.get()) return;
        Data data = PLAYERS.computeIfAbsent(player.getUuid(), ignored -> new Data());
        ServerWorld world = player.getServer().getWorld(dimension);
        data.home = pos != null && world != null && RebaseEngine.isUnbound(world) ? new Anchor(position(world, pos), angle, forced) : null;
    }

    /** Translate vanilla's field without resampling the exact home from its physical projection. */
    public static void projectedSpawn(ServerPlayerEntity player, RegistryKey<World> dimension, BlockPos pos) {
        boolean previous = PROJECTING.get();
        PROJECTING.set(true);
        try {
            player.setSpawnPoint(dimension, pos, player.getSpawnAngle(), player.isSpawnForced(), false);
        } finally {
            if (previous) PROJECTING.set(true);
            else PROJECTING.remove();
        }
    }

    /** Native onDeath is the authority; read/copy of its physical GlobalPos must not recapture it in another frame. */
    public static void deathRecorded(ServerPlayerEntity player) {
        Data data = PLAYERS.computeIfAbsent(player.getUuid(), ignored -> new Data());
        ServerWorld world = player.getServerWorld();
        data.lastDeath = RebaseEngine.isUnbound(world)
                && RebaseEngine.of(world.getServer()).frameOf(world) != null
                ? position(world, player.getBlockPos()) : null;
    }

    static GameplayPosition lastDeath(ServerPlayerEntity player) {
        Data data = PLAYERS.get(player.getUuid());
        return data == null ? null : data.lastDeath;
    }

    public static Anchor home(ServerPlayerEntity player) {
        Data data = PLAYERS.get(player.getUuid());
        return data == null ? null : data.home;
    }

    public static LogicalTravel.State travel(ServerPlayerEntity player) {
        return PLAYERS.computeIfAbsent(player.getUuid(), ignored -> new Data()).travel;
    }
    public static void travel(ServerPlayerEntity player, LogicalTravel.State state) {
        PLAYERS.computeIfAbsent(player.getUuid(), ignored -> new Data()).travel = state;
    }

    public static void writePlayer(ServerPlayerEntity player, NbtCompound nbt) {
        Data data = PLAYERS.computeIfAbsent(player.getUuid(), ignored -> new Data());
        NbtCompound stored = new NbtCompound();
        stored.putInt("format", 1);
        SaveReceipt receipt = SAVING.get();
        boolean publishingArrival = receipt != null && receipt.player() == player;
        // Disconnect can save the player before the first tick has restored the exact frame.
        if (!publishingArrival && data.login != null && FrameEvents.awaitingPlacement(player, player.getServerWorld()))
            data.lastSavedPosition = data.login;
        else if (RebaseEngine.isUnbound(player.getWorld())) data.lastSavedPosition = TeleportService.position(player);
        else if (!player.getWorld().getRegistryKey().equals(RebaseEngine.LIMBO)) data.lastSavedPosition = null;
        if (data.lastSavedPosition != null)
            stored.putByteArray("position", encode(player.getServer(), data.lastSavedPosition));
        if (publishingArrival) stored.putUuid("save_receipt", receipt.id());
        if (data.lastDeath != null) stored.putByteArray("last_death", encode(player.getServer(),data.lastDeath));
        if (data.home != null) {
            stored.putByteArray("home", encode(player.getServer(),data.home.position()));
            stored.putFloat("angle", data.home.angle());
            stored.putBoolean("forced", data.home.forced());
        }
        if (data.travel.netherEntry() != null) stored.putByteArray("nether_entry", encode(player.getServer(), data.travel.netherEntry()));
        if (data.travel.completed() != null) stored.putUuid("completed_journey", data.travel.completed());
        nbt.put(KEY, stored);
    }

    public static void readPlayer(ServerPlayerEntity player, NbtCompound nbt) {
        if (!nbt.contains(KEY, NbtElement.COMPOUND_TYPE)) return;
        NbtCompound stored = nbt.getCompound(KEY);
        if (stored.getInt("format") != 1) throw new IllegalArgumentException("Unknown UNBOUND gameplay save format");
        Data data = new Data();
        if (stored.contains("last_death", NbtElement.BYTE_ARRAY_TYPE)) data.lastDeath = decode(player.getServer(), stored.getByteArray("last_death"));
        if (stored.contains("position", NbtElement.BYTE_ARRAY_TYPE)) {
            data.login = decode(player.getServer(), stored.getByteArray("position"));
            data.lastSavedPosition = data.login;
        }
        if (stored.contains("home", NbtElement.BYTE_ARRAY_TYPE)) data.home = new Anchor(decode(player.getServer(),stored.getByteArray("home")), stored.getFloat("angle"), stored.getBoolean("forced"));
        data.travel = new LogicalTravel.State(stored.contains("nether_entry", NbtElement.BYTE_ARRAY_TYPE)
                ? decode(player.getServer(), stored.getByteArray("nether_entry")) : null,
                stored.containsUuid("completed_journey") ? stored.getUuid("completed_journey") : null);
        PLAYERS.put(player.getUuid(), data);
    }

    static UUID saveWithReceipt(ServerPlayerEntity player, Runnable save) {
        UUID id = UUID.randomUUID();
        SAVING.set(new SaveReceipt(player, id));
        try {
            save.run();
            return id;
        } finally {
            SAVING.remove();
        }
    }

    /** Observe only. The rebase mailbox and travel journal retain priority at tick end. */
    public static boolean needsLoginPlacement(ServerPlayerEntity player) {
        var data = PLAYERS.get(player.getUuid());
        var world = player.getServerWorld();
        if (data == null || data.login == null || !RebaseEngine.isUnbound(world)) return false;
        var frame = RebaseEngine.of(world.getServer()).frameOf(world);
        if (frame == null || world.isOutOfHeightLimit(player.getBlockPos())) return true;
        try {
            return !frame.state().project(data.login).equals(PlayerPositionAuthority.nativePosition(player));
        } catch (IllegalArgumentException outsideWindow) {
            return true;
        }
    }

    /** Called after travel-journal recovery; callers give durable in-flight travel priority over the older player save. */
    public static CompletableFuture<TeleportService.Result> restoreLogin(ServerPlayerEntity player) {
        Data data = PLAYERS.get(player.getUuid());
        if (data == null || data.login == null) return CompletableFuture.completedFuture(new TeleportService.Result(true, "no logical login address"));
        GameplayPosition destination = data.login;
        var world = player.getServerWorld();
        var engine = RebaseEngine.of(player.getServer());
        var frame = engine.frameOf(world);
        // A valid saved native pose already owns terrain in the active window. Restoring its
        // exact residual requires no travel, even outside the preparation threshold for new arrivals.
        if (frame != null && frame.space().equals(destination.space()) && !engine.busy(world)
                && !world.isOutOfHeightLimit(player.getBlockPos())) {
            try {
                if (PlayerPositionAuthority.bindIfProjected(player, frame.state(), destination)) {
                    data.login = null;
                    return CompletableFuture.completedFuture(new TeleportService.Result(true, "restored in the active frame"));
                }
            } catch (IllegalArgumentException outsideWindow) {
                // The saved position needs ordinary durable travel into another window.
            }
        }
        data.login = null;
        return TeleportService.teleport(player, destination);
    }

    private static ServerWorld defaultOverworld(ServerPlayerEntity player) {
        var server = player.getServer();
        var primary = server.getOverworld();
        if (RebaseEngine.isUnbound(primary) && !RebaseEngine.legacyDimension(player.getServerWorld().getRegistryKey()))
            return primary;
        return server.getWorld(OVERWORLD);
    }

    public static Anchor worldSpawn(ServerWorld world) {
        if (!RebaseEngine.isUnbound(world)) return null;
        return spawnState(world).anchor;
    }

    static SpawnState spawnState(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(nbt->SpawnState.read(world.getServer(),nbt), () -> {
            // Native getters now expose this logical state; initialize from raw native properties
            // once so first access cannot recursively request the state being created.
            var properties = world.getLevelProperties();
            return new SpawnState(world.getServer(), new Anchor(position(world,
                    new BlockPos(properties.getSpawnX(), properties.getSpawnY(), properties.getSpawnZ())), properties.getSpawnAngle(), true));
        }, "unbound_spawn");
    }

    /** End return uses native observational bed/anchor validation and a safe native offset, without consuming a charge. */
    public static CompletableFuture<TeleportService.Result> returnFromEnd(ServerPlayerEntity player, Anchor anchor) {
        return returnFromEnd(player, anchor, false);
    }

    private static CompletableFuture<TeleportService.Result> returnFromEnd(ServerPlayerEntity player, Anchor anchor, boolean global) {
        return TeleportService.teleport(player, anchor.position()).thenCompose(result -> {
            if (!result.ok()) return CompletableFuture.completedFuture(result);
            ServerWorld world = player.getServerWorld();
            var nativePosition = PlayerEntity.findRespawnPosition(world, player.getBlockPos(), anchor.angle(), global || anchor.forced(), true);
            if (nativePosition.isEmpty() && !global) {
                ServerWorld fallback = defaultOverworld(player);
                if (fallback == null) fallback = world;
                return returnFromEnd(player, worldSpawn(fallback), true);
            }
            Vec3d position = nativePosition.orElseGet(() -> {
                BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, player.getBlockPos());
                return top.getY() > world.getBottomY() ? Vec3d.ofBottomCenter(top) : player.getPos();
            });
            var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
            var exact = frame.capture(position.x, position.y, position.z);
            return TeleportService.teleport(player, exact);
        });
    }

    public static void worldSpawnChanged(ServerWorld world, BlockPos pos, float angle) {
        if (!RebaseEngine.isUnbound(world) || RebaseEngine.of(world.getServer()).frameOf(world) == null) return;
        worldSpawnChanged(world, new Anchor(position(world, pos), angle, true));
    }

    public static void worldSpawnChanged(ServerWorld world, Anchor anchor) {
        if (!RebaseEngine.isUnbound(world) || RebaseEngine.of(world.getServer()).frameOf(world) == null) return;
        if (!anchor.position().space().value().equals(world.getRegistryKey().getValue().toString()))
            throw new IllegalArgumentException("Logical spawn belongs to another dimension");
        var state = world.getPersistentStateManager().getOrCreate(nbt->SpawnState.read(world.getServer(),nbt), () -> new SpawnState(world.getServer(), anchor), "unbound_spawn");
        state.anchor = anchor;
        state.markDirty();
    }

    public static boolean deferRespawn(ServerPlayerEntity player, boolean alive) {
        if (NATIVE_RESPAWN.get() || alive) return false;
        if (home(player) == null && !RebaseEngine.isUnbound(player.getWorld())) return false;
        respawn(player, alive);
        return true;
    }

    public static CompletableFuture<ServerPlayerEntity> respawn(ServerPlayerEntity player, boolean alive) {
        CompletableFuture<ServerPlayerEntity> pending = RESPAWNS.get(player.getUuid());
        if (pending != null) return pending;
        var done = new CompletableFuture<ServerPlayerEntity>();
        RESPAWNS.put(player.getUuid(), done);
        done.whenComplete((replacement, failure) -> RESPAWNS.remove(player.getUuid(), done));
        Anchor home = home(player);
        ServerWorld defaultWorld = defaultOverworld(player);
        if (defaultWorld == null) defaultWorld = player.getServerWorld();
        Anchor fallback = worldSpawn(defaultWorld);
        Anchor chosen = home == null ? fallback : home;
        if (chosen == null) { done.completeExceptionally(new IllegalStateException("No logical respawn destination")); return done; }
        // Even a nearby preflight must finish after the caller assigns the native return value to its handler.
        queueRespawn(player, done, () -> prepareRespawn(player, alive, chosen, home == null, fallback, done));
        return done;
    }

    private static void queueRespawn(ServerPlayerEntity player, CompletableFuture<ServerPlayerEntity> done, Runnable step) {
        if (done.isDone()) return;
        RESPAWN_STEPS.add(() -> {
            if (done.isDone()) return;
            if (player.getServer().getPlayerManager().getPlayer(player.getUuid()) != player) {
                done.completeExceptionally(new IllegalStateException("Respawning player disconnected or was replaced"));
                return;
            }
            try {
                step.run();
            } catch (Throwable error) {
                done.completeExceptionally(error);
                Unbound.LOGGER.error("UNBOUND logical respawn failed", error);
            }
        });
    }

    private static void prepareRespawn(ServerPlayerEntity player, boolean alive, Anchor chosen, boolean global, Anchor fallback,
                                       CompletableFuture<ServerPlayerEntity> done) {
        // Server.execute may run inline inside chunk completion. The replacement constructor can
        // synchronously request more chunks, so only enqueue here, even on the server thread.
        var server = player.getServer();
        TeleportService.teleport(player, chosen.position()).whenComplete((result, failure) -> server.execute(() ->
            queueRespawn(player, done, () -> {
                if (failure != null || !result.ok()) {
                    String message = failure != null ? failure.toString() : result.message();
                    player.sendMessage(Text.literal("Respawn could not prepare its logical destination: " + message));
                    done.completeExceptionally(failure != null ? failure : new IllegalStateException(message));
                    return;
                }
                finishRespawn(player, alive, chosen, global, fallback, done);
            })));
    }

    private static void finishRespawn(ServerPlayerEntity player, boolean alive, Anchor chosen, boolean global, Anchor fallback,
                                      CompletableFuture<ServerPlayerEntity> done) {
        ServerWorld world = player.getServerWorld();
        // A tick can pass after arrival. Resolve the original anchor, never a moved player's block.
        var frame = RebaseEngine.of(world.getServer()).frameOf(world);
        BlockPos pos = LogicalWorldSpawn.project(frame == null ? null : frame.state(), chosen, world.getBottomY(), world.getTopY())
                .orElseThrow(() -> new IllegalStateException("Respawn destination left the prepared frame"));
        // The preflight is observational: native respawn alone consumes an anchor charge.
        if (!global && PlayerEntity.findRespawnPosition(world, pos, chosen.angle(), chosen.forced(), true).isEmpty() && fallback != null) {
            player.sendMessage(Text.translatable("block.minecraft.spawn.not_valid"));
            player.setSpawnPoint(World.OVERWORLD, null, 0, false, false);
            prepareRespawn(player, alive, fallback, true, null, done);
            return;
        }
        ServerPlayerEntity replacement;
        try {
            PROJECTING.set(true);
            player.setSpawnPoint(world.getRegistryKey(), pos, chosen.angle(), global || chosen.forced(), false);
            NATIVE_RESPAWN.set(true);
            replacement = player.getServer().getPlayerManager().respawnPlayer(player, alive);
            replacement.networkHandler.player = replacement;
            if (global) replacement.setSpawnPoint(World.OVERWORLD, null, 0, false, false);
            if (!alive && player.getServer().isHardcore()) {
                replacement.changeGameMode(GameMode.SPECTATOR);
                replacement.getWorld().getGameRules().get(GameRules.SPECTATORS_GENERATE_CHUNKS).set(false, player.getServer());
            }
        } finally { NATIVE_RESPAWN.remove(); PROJECTING.remove(); }
        done.complete(replacement);
    }

    public static byte[] encode(GameplayPosition position) { return GameplayAddressPersistence.encode(position); }
    public static byte[] encode(MinecraftServer server,GameplayPosition position) { return GameplayAddressPersistence.encode(server,position); }
    public static GameplayPosition decode(byte[] bytes) { return GameplayAddressPersistence.decode(bytes); }
    public static GameplayPosition decode(MinecraftServer server,byte[] bytes) { return GameplayAddressPersistence.decode(server,bytes); }

    static final class SpawnState extends PersistentState {
        final MinecraftServer server;
        Anchor anchor;
        LogicalWorldSpawn.Projection projection;
        SpawnState(MinecraftServer server,Anchor anchor) { this.server=server;this.anchor = anchor; markDirty(); }
        static SpawnState read(MinecraftServer server,NbtCompound nbt) { return new SpawnState(server,new Anchor(decode(server,nbt.getByteArray("position")), nbt.getFloat("angle"), true)); }
        @Override public NbtCompound writeNbt(NbtCompound nbt) {
            nbt.putByteArray("position", encode(server,anchor.position()));
            nbt.putFloat("angle", anchor.angle());
            return nbt;
        }
    }
}
