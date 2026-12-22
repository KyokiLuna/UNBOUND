package dev.kyoki.unbound.gameplay;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.FaultInjector;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.mixin.PlayerManagerSaveAccess;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Single-player remote travel. The old working set must drain before selecting a distant window. */
public final class TeleportService {
    public record Result(boolean ok, String message) { }
    private static final Set<UUID> TRAVELLING = new HashSet<>();
    private TeleportService() { }

    /** Player tickets load the temporary floor. Never wait on generation from a network tick. */
    public static boolean awaitingParkingTerrain(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        if (!RebaseEngine.LIMBO.equals(world.getRegistryKey()) || !TRAVELLING.contains(player.getUuid())) return false;
        // Fluid and collision checks can reach across the corner at the parking position.
        var bounds = player.getBoundingBox().expand(1.0);
        var chunks = world.getChunkManager();
        for (int x = MathHelper.floor(bounds.minX) >> 4; x <= MathHelper.floor(bounds.maxX) >> 4; x++) {
            for (int z = MathHelper.floor(bounds.minZ) >> 4; z <= MathHelper.floor(bounds.maxZ) >> 4; z++) {
                if (chunks.getWorldChunk(x, z) == null) return true;
            }
        }
        return false;
    }

    public static GameplayPosition position(ServerPlayerEntity player) {
        var frame = RebaseEngine.of(player.getServer()).frameOf(player.getServerWorld());
        if (frame == null) throw new IllegalArgumentException("This dimension is not an UNBOUND dimension.");
        return PlayerPositionAuthority.capture(player, frame.state());
    }

    public static FrameState centeredFrame(GameplayPosition target) {
        return new FrameState(new SimulationOrigin(target.space(),target.centeredSectorX(),target.centeredSectorZ()),target.centeredSectorY());
    }

    private static FrameState centeredFrame(ServerWorld world, GameplayPosition target) {
        if (!dev.kyoki.unbound.pager.mc.UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey())))
            return centeredFrame(target);
        var vertical = target.centeredVerticalPage();
        return new FrameState(new SimulationOrigin(target.space(), target.centeredSectorX(), target.centeredSectorZ()), vertical.sector(), vertical.pageOffset());
    }

    private static int verticalThreshold(ServerWorld world) {
        return dev.kyoki.unbound.pager.mc.UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))
                ? dev.kyoki.unbound.spatial.VerticalOrigin.PAGE_BLOCKS / 2 : dev.kyoki.unbound.spatial.FrameConstants.Y_REBASE_THRESHOLD_BLOCKS;
    }

    static boolean fitsPreparedWindow(ServerWorld world, double x, double y, double z) {
        return Math.abs(x) < dev.kyoki.unbound.spatial.FrameConstants.REBASE_THRESHOLD_BLOCKS
                && Math.abs(z) < dev.kyoki.unbound.spatial.FrameConstants.REBASE_THRESHOLD_BLOCKS
                && Math.abs(y) < verticalThreshold(world)
                && y >= world.getBottomY() + 4 && y < world.getTopY() - 4;
    }

    /** Non-player portal preparation uses the same empty-world transaction, without creating a player. */
    public static CompletableFuture<Result> prepareWindow(ServerWorld world, GameplayPosition target) {
        RebaseEngine engine = RebaseEngine.of(world.getServer());
        if (engine.frameOf(world) == null || !engine.frameOf(world).space().equals(target.space())) return refused("Unavailable destination frame.");
        FrameState current = engine.frameOf(world).state();
        FrameState destination = centeredFrame(world, target);
        if (!RebaseEngine.supportsFrame(world, destination)) return refused("This dimension uses the legacy coordinate format.");
        try {
            PhysicalPosition at = current.project(target);
            if (fitsPreparedWindow(world, at.x(), at.y(), at.z()))
                return CompletableFuture.completedFuture(new Result(true,"window ready"));
        } catch (IllegalArgumentException outside) { }
        return engine.requestUnoccupied(world,destination).thenApply(result -> new Result(result.ok(),result.message()));
    }

    public static CompletableFuture<Result> teleport(ServerPlayerEntity player, GameplayPosition target) {
        return teleportJourney(player, target, LogicalTravel.capture(player, target));
    }

    /** Portal preparation captured this source before its asynchronous native exit search. */
    static CompletableFuture<Result> teleport(ServerPlayerEntity player, GameplayPosition target, GameplayPosition source,
                                               GameplayPosition priorEntry, float yaw, float pitch) {
        return teleportJourney(player, target, new LogicalTravel.Journey(UUID.randomUUID(), source, target, yaw, pitch, priorEntry));
    }

    private static CompletableFuture<Result> teleportJourney(ServerPlayerEntity player, GameplayPosition target, LogicalTravel.Journey journey) {
        return teleportJourney(player, target, journey, false);
    }
    private static CompletableFuture<Result> teleportJourney(ServerPlayerEntity player, GameplayPosition target, LogicalTravel.Journey journey, boolean replay) {
        MinecraftServer server = player.getServer();
        RebaseEngine engine = RebaseEngine.of(server);
        ServerWorld world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD,new Identifier(target.space().value())));
        if (world == null || !RebaseEngine.isUnbound(world.getRegistryKey()) || engine.frameOf(world) == null)
            return refused("The destination is not an available UNBOUND dimension.");
        if (engine.anyBusy() || TRAVELLING.contains(player.getUuid())) return refused("A frame transition is already running.");
        if (engine.ownsReturn(player) || (!replay && hasPending(player)))
            return refused("An earlier transition must finish restoring this player first.");
        FrameState destination = centeredFrame(world,target);
        if (!RebaseEngine.supportsFrame(world, destination)) return refused("This dimension uses the legacy coordinate format.");
        PhysicalPosition at = destination.project(target);
        if (at.y() < world.getBottomY() + 4 || at.y() >= world.getTopY() - 4)
            return refused("The destination dimension does not support this vertical window.");
        FrameState old = engine.frameOf(world).state();
        // A nearby address keeps the current working set and requires no frame transition.
        try {
            PhysicalPosition local = old.project(target);
            if (fitsPreparedWindow(world, local.x(), local.y(), local.z())) {
                try { writePending(server,player.getUuid(),journey); }
                catch (IOException e) { return refused("Could not save the travel recovery record: " + e.getMessage()); }
                // Bootstrap entry and a retry from parking have no player tickets in the destination.
                if (!RebaseEngine.isUnbound(player.getServerWorld().getRegistryKey()))
                    return prepareArrival(player, world, old, local, target, journey, replay);
                return CompletableFuture.completedFuture(arrive(player,world,local,target,journey,replay));
            }
        } catch (IllegalArgumentException outside) { /* A remote address needs the journal transaction below. */ }
        if (world.getPlayers().stream().anyMatch(p -> p != player) || !world.getForcedChunks().isEmpty())
            return refused("A remote window cannot move while another player or forced chunk occupies it.");
        ServerWorld limbo = server.getWorld(RebaseEngine.LIMBO);
        if (limbo == null) return refused("The transition dimension is unavailable.");
        ServerWorld source = player.getServerWorld();
        Vec3d before = player.getPos();
        GameplayPosition sourceLogical = RebaseEngine.isUnbound(source.getRegistryKey()) ? position(player) : null;
        try { writePending(server,player.getUuid(),journey); }
        catch (IOException e) { return refused("Could not save the travel recovery record: " + e.getMessage()); }
        TRAVELLING.add(player.getUuid());
        RebaseEngine.park(player, limbo);
        // A supporting block belongs to the old physical world, including on a parking leg.
        player.setOnGround(false);
        CompletableFuture<Result> done = new CompletableFuture<>();
        engine.requestUnoccupied(world,destination).whenComplete((result,error) -> server.execute(() -> {
            TRAVELLING.remove(player.getUuid());
            if (error == null && result.ok()) {
                if (server.getPlayerManager().getPlayer(player.getUuid()) == player) {
                    prepareArrival(player, world, result.after(), at, target, journey, replay)
                            .thenAccept(done::complete);
                } else {
                    done.complete(new Result(true,"The window is ready; durable travel recovery will place the player on their next login."));
                }
            } else {
                String message = error != null ? error.toString() : result.message();
                // A post-commit recovery failure cannot reuse source physical coordinates in the newly selected chart.
                if (!engine.frameOf(world).state().equals(old)) {
                    done.complete(new Result(false,message + "; the destination frame is committed and durable travel recovery remains pending."));
                } else if (server.getPlayerManager().getPlayer(player.getUuid()) == player) {
                    try {
                        PhysicalPosition rollback;
                        if (sourceLogical == null) rollback = new PhysicalPosition(before.x,before.y,before.z);
                        else {
                            var currentSource = engine.frameOf(source).state();
                            rollback = currentSource.project(sourceLogical);
                        }
                        Result restored = arrive(player,source,rollback,sourceLogical,null,false);
                        done.complete(new Result(false,message + (restored.ok() ? "; returned to the exact source." : "; " + restored.message())));
                    } catch (RuntimeException unavailable) {
                        done.complete(new Result(false,message + "; source frame is unavailable; durable travel recovery remains pending."));
                    }
                } else done.complete(new Result(false,message + "; durable travel recovery remains pending for the next login."));
            }
        }));
        return done;
    }

    private static CompletableFuture<Result> prepareArrival(ServerPlayerEntity player, ServerWorld world,
            FrameState frame, PhysicalPosition at, GameplayPosition exact, LogicalTravel.Journey journey, boolean replay) {
        var server = world.getServer();
        var source = player.getServerWorld();
        var engine = RebaseEngine.of(server);
        UUID id = player.getUuid();
        TRAVELLING.add(id);
        CompletableFuture<Result> arrival;
        try {
            arrival = TravelChunkRequests.withLanding(player, world, at, () -> {
                if (server.getPlayerManager().getPlayer(id) != player || player.getServerWorld() != source)
                    return new Result(false, "Player left during arrival. Durable travel recovery remains pending.");
                if (engine.busy(world) || engine.frameOf(world).state() != frame)
                    return new Result(false, "Destination changed during arrival. Durable travel recovery remains pending.");
                // getLandingBlockState otherwise queries the bootstrap or parking floor in the new world.
                player.setOnGround(false);
                return arrive(player, world, at, exact, journey, replay);
            });
        } catch (RuntimeException failure) {
            arrival = CompletableFuture.failedFuture(failure);
        }
        // Cleanup belongs to the transaction even if a command stops observing its result.
        return arrival.handle((result, failure) -> {
            TRAVELLING.remove(id);
            if (failure == null) return result;
            Unbound.LOGGER.error("UNBOUND: failed to prepare landing for {}", id, failure);
            return new Result(false, "Destination terrain failed. Durable travel recovery remains pending: " + failure);
        }).copy();
    }

    private static void place(ServerPlayerEntity player,ServerWorld world,PhysicalPosition at,LogicalTravel.Journey journey) {
        float yaw = journey != null && journey.yaw() != null ? journey.yaw() : player.getYaw();
        float pitch = journey != null && journey.pitch() != null ? journey.pitch() : player.getPitch();
        LogicalTravel.placement(() -> player.teleport(world,at.x(),at.y(),at.z(),yaw,pitch));
        player.setVelocity(Vec3d.ZERO); player.fallDistance = 0;
    }
    private static Result arrive(ServerPlayerEntity player, ServerWorld world, PhysicalPosition at,
                                 GameplayPosition exact, LogicalTravel.Journey journey, boolean replay) {
        var before = GameplayAnchors.travel(player); boolean saved = false;
        try {
            place(player,world,at,journey);
            if (exact != null) PlayerPositionAuthority.bind(player, RebaseEngine.of(world.getServer()).frameOf(world).state(), exact);
            FaultInjector.boundary("travel-placed");
            LogicalTravel.apply(player, journey, replay);
            persistPlayer(player, exact); saved = true;
            FaultInjector.boundary("travel-player-saved");
            clearPending(player.getServer(),player.getUuid());
            return new Result(true,"arrived");
        } catch (IOException | RuntimeException failure) {
            if (!saved) GameplayAnchors.travel(player, before);
            Unbound.LOGGER.error("UNBOUND: player placement/save did not complete; travel recovery remains pending for {}",player.getUuid(),failure);
            return new Result(false,"Travel recovery remains pending: " + failure);
        }
    }

    private static void writePending(MinecraftServer server,UUID player,LogicalTravel.Journey journey) throws IOException {
        try{AtomicFiles.write(pendingFile(server,player),new Gson().toJson(LogicalTravel.pending(server,journey)));}
        catch(RuntimeException failure){throw new IOException("Could not persist exact travel coordinates",failure);}
    }

    /** Publish and verify a single arrived player, including the integrated host's login snapshot. */
    public static void persistPlayer(ServerPlayerEntity player, GameplayPosition exact) throws IOException {
        MinecraftServer server = player.getServer();
        UUID receipt = GameplayAnchors.saveWithReceipt(player,
                () -> ((PlayerManagerSaveAccess) server.getPlayerManager()).unbound$savePlayerData(player));
        if (server.isHost(player.getGameProfile())) {
            // MinecraftServer.save's level-data tail, after IntegratedPlayerManager updated userData.
            var properties = server.getSaveProperties();
            properties.getMainWorldProperties().setWorldBorder(server.getOverworld().getWorldBorder().write());
            properties.setCustomBossEvents(server.getBossBarManager().toNbt());
            ((dev.kyoki.unbound.gameplay.mixin.MinecraftServerSaveSessionAccess)server).unbound$saveSession()
                    .backupLevelDataFile(server.getRegistryManager(), properties, server.getPlayerManager().getUserData());
        }
        Path playerFile = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(player.getUuidAsString()+".dat");
        requirePosition(player, NbtIo.readCompressed(playerFile.toFile()), exact, receipt);
        forceFile(playerFile);
        if (server.isHost(player.getGameProfile())) {
            Path level = server.getSavePath(WorldSavePath.ROOT).resolve("level.dat");
            NbtCompound saved = NbtIo.readCompressed(level.toFile());
            requirePosition(player, saved.getCompound("Data").getCompound("Player"), exact, receipt);
            forceFile(level);
        }
    }

    private static void requirePosition(ServerPlayerEntity player, NbtCompound saved, GameplayPosition expected, UUID receipt) throws IOException {
        var nativePose = saved.getList("Pos", NbtElement.DOUBLE_TYPE);
        var dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        if (!dimension.equals(saved.getString("Dimension")) || nativePose.size() != 3
                || nativePose.getDouble(0) != player.getX() || nativePose.getDouble(1) != player.getY()
                || nativePose.getDouble(2) != player.getZ())
            throw new IOException("Native player save does not contain the arrived world and physical pose");
        NbtCompound gameplay = saved.getCompound(GameplayAnchors.KEY);
        if (!gameplay.containsUuid("save_receipt") || !receipt.equals(gameplay.getUuid("save_receipt")))
            throw new IOException("Native player save did not publish the current snapshot");
        if (expected != null && (!gameplay.contains("position") || !expected.equals(GameplayAnchors.decode(player.getServer(), gameplay.getByteArray("position")))))
            throw new IOException("Native player save does not contain the arrived logical position");
        if (expected == null && gameplay.contains("position")) throw new IOException("Native vanilla player save retained an obsolete logical position");
    }
    private static void forceFile(Path path) throws IOException {
        try (FileChannel file = FileChannel.open(path,StandardOpenOption.WRITE)) { file.force(true); }
        try (FileChannel directory = FileChannel.open(path.toAbsolutePath().getParent(),StandardOpenOption.READ)) { directory.force(true); }
        catch (UnsupportedOperationException unsupportedDirectoryFsync) { /* The native atomic replacement remains available on this platform. */ }
    }
    private static CompletableFuture<Result> refused(String message) { return CompletableFuture.completedFuture(new Result(false,message)); }
    private static Path pendingFile(MinecraftServer server,UUID player) {
        return server.getSavePath(WorldSavePath.ROOT).resolve("unbound-travel").resolve(player+".json");
    }
    public static boolean hasPending(ServerPlayerEntity player) { return Files.exists(pendingFile(player.getServer(),player.getUuid())); }
    public static void reset() { TRAVELLING.clear(); }
    /** Retry a parked recovery when another transition prevented its first login attempt. */
    public static void tick(MinecraftServer server) {
        if (server.getTicks() % 20 != 0 || RebaseEngine.of(server).anyBusy()) return;
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList())
            if (!TRAVELLING.contains(player.getUuid()) && !RebaseEngine.of(server).ownsReturn(player)) recover(player);
    }
    private static void clearPending(MinecraftServer server,UUID player) {
        Path file = pendingFile(server,player);
        if (!Files.exists(file)) return;
        try { AtomicFiles.delete(file); }
        catch (IOException e) { Unbound.LOGGER.error("UNBOUND: could not clear completed travel for {}",player,e); }
    }
    /** Invoked before the generic limbo fallback, also covering integrated-host saves. */
    public static boolean recover(ServerPlayerEntity player) {
        // JOIN restoration runs at tick end. An earlier command in that tick may already
        // own this player and journal. The completion handler or a later tick handles rejoin.
        if (TRAVELLING.contains(player.getUuid())) return true;
        Path file = pendingFile(player.getServer(),player.getUuid());
        if (!Files.exists(file)) return false;
        try {
            var journey = LogicalTravel.pending(player.getServer(),new Gson().fromJson(AtomicFiles.read(file),JsonObject.class));
            teleportJourney(player,journey.target(),journey,true).thenAccept(result -> {
                if (!result.ok()) Unbound.LOGGER.error("UNBOUND: travel recovery for {} deferred: {}",player.getName().getString(),result.message());
            });
            return true;
        } catch (IOException | RuntimeException e) {
            Unbound.LOGGER.error("UNBOUND: invalid travel recovery record for {}",player.getUuid(),e);
            return false;
        }
    }
}
