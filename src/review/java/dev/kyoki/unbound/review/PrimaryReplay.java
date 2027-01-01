package dev.kyoki.unbound.review;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.client.UnboundClient;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalWorldSpawn;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.BackupPromptScreen;
import net.minecraft.client.gui.screen.CreditsScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.dimension.NetherPortal;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.level.LevelInfo;

/** Isolated integrated-server test of an authored Normal primary under the real Minecraft key. */
final class PrimaryReplay {
    private static final String FOLDER = "UNBOUND-Primary";
    private final GameplayPosition remote = CoordinateText.parse(new SpaceId("minecraft:overworld"),
            "1000000000037.625", "345.5", "-1000000000019.125");
    // Independent decimal division by eight, including negative floor and exact fractional parts.
    private final GameplayPosition nether = CoordinateText.parse(new SpaceId("minecraft:the_nether"),
            "125000000004.703125", "345.5", "-125000000002.390625");
    private final GameplayPosition arena = CoordinateText.parse(new SpaceId("minecraft:the_end"), "100", "49", "0");
    private final GameplayPosition farEnd = CoordinateText.parse(arena.space(), "-1000000000037", "49", "1000000000019");
    private List<Integer> gateways;
    private ServerPlayerEntity creditsPlayer;
    private GameplayAnchors.Anchor spawn;
    private GameplayPosition origin;
    private CompletableFuture<?> work;
    private int step;
    private boolean prompt;

    // These fields are owned by the integrated server thread. Observe across full
    // ticks, never from a task that can run inside a synchronous chunk request.
    private CompletableFuture<Void> waiting;
    private UUID dragon;
    private long began, previous, longest;
    private int ticks;

    void register() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ServerTickEvents.END_SERVER_TICK.register(this::observeFight);
    }

    private CompletableFuture<Void> enterArena(ServerPlayerEntity player) {
        require(waiting == null, "Overlapping dragon measurements");
        waiting = new CompletableFuture<>();
        began = previous = System.nanoTime();
        longest = ticks = 0;
        player.moveToWorld(player.getServer().getWorld(World.END));
        return waiting;
    }

    private void observeFight(MinecraftServer server) {
        if (waiting == null) return;
        var pending = waiting;
        try {
            long now = System.nanoTime();
            longest = Math.max(longest, now - previous);
            previous = now;
            ticks++;
            require(now - began < 90_000_000_000L, "Dragon never became active");
            var end = server.getWorld(World.END);
            var fight = end.getEnderDragonFight();
            if (end.getPlayers().isEmpty() || fight == null || fight.getDragonUuid() == null) return;
            var live = end.getAliveEnderDragons();
            if (live.isEmpty()) return;
            require(live.size() == 1 && live.get(0) == end.getEntity(fight.getDragonUuid()),
                    "Missing or duplicated fight dragon");
            if (live.get(0).age == 0) return;
            var data = fight.toData();
            require(!data.needsStateScanning() && !data.dragonKilled() && data.exitPortalLocation().isPresent()
                    && gateways.equals(data.gateways().orElseThrow()), "Incomplete native fight");
            boolean first = dragon == null;
            if (first) dragon = fight.getDragonUuid();
            require(dragon.equals(fight.getDragonUuid()), "The original dragon was replaced after unload");
            Unbound.LOGGER.info("UNBOUND_PRIMARY dragon {} id={} ticks={} elapsed_us={} max_gap_us={}",
                    first ? "first" : "restored", dragon, ticks, (now - began) / 1000, longest / 1000);
            waiting = null;
            pending.complete(null);
        } catch (RuntimeException failure) {
            waiting = null;
            pending.completeExceptionally(failure);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private boolean rendered(MinecraftClient game, GameplayPosition expected) {
        if (game.currentScreen != null || game.getOverlay() != null || game.player == null || game.world == null) return false;
        var space = expected == null ? remote.space() : expected.space();
        if (!game.world.getRegistryKey().getValue().toString().equals(space.value())) return false;
        require(game.world.getHeight() == 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, "Wrong client world or height");
        var hud = UnboundClient.logicalPosition();
        return hud != null && (expected == null || expected.equals(hud.position()))
                && game.worldRenderer.isRenderingReady(game.player.getBlockPos());
    }

    private static ServerPlayerEntity checked(MinecraftClient game) {
        return checked(game, World.OVERWORLD);
    }

    private static ServerPlayerEntity checked(MinecraftClient game, RegistryKey<World> key) {
        var server = game.getServer();
        var player = server.getPlayerManager().getPlayerList().get(0);
        var world = server.getWorld(key);
        require(player.getServerWorld() == world && world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator
                && world.getHeight() == 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS
                && !TeleportService.hasPending(player) && !RebaseEngine.of(server).anyBusy(), "Primary authority missing");
        return player;
    }

    private void checkRemote(ServerPlayerEntity player, boolean write) {
        var world = player.getServerWorld();
        require(remote.equals(TeleportService.position(player)) && spawn.equals(GameplayAnchors.worldSpawn(world))
                && LogicalWorldSpawn.projected(world).isEmpty(), "Remote pose or original spawn drifted");
        var marker = player.getBlockPos().down();
        if (write) require(world.setBlockState(marker, Blocks.EMERALD_BLOCK.getDefaultState()), "Cannot place marker");
        require(world.getBlockState(marker).isOf(Blocks.EMERALD_BLOCK), "Missing remote edit");
    }

    // Author a dry linked pair so the independent arithmetic oracle has a unique exact aperture.
    private static void aperture(ServerWorld world, BlockPos base) {
        for (int x = -2; x <= 3; ++x) for (int y = -1; y <= 4; ++y) for (int z = -2; z <= 2; ++z) {
            boolean shell = x == -2 || x == 3 || z == -2 || z == 2 || y == -1 || y == 4;
            boolean rim = z == 0 && y <= 3 && (x == -1 || x == 2 || y == 3);
            world.setBlockState(base.add(x, y, z), (shell || rim ? Blocks.OBSIDIAN : Blocks.AIR).getDefaultState());
        }
        NetherPortal.getNewPortal(world, base, Direction.Axis.X).orElseThrow().createPortal();
    }

    private CompletableFuture<Void> linkedPair(ServerPlayerEntity player) {
        var from = player.getServerWorld();
        var server = from.getServer();
        var destination = server.getWorld(World.NETHER);
        require(RebaseEngine.isUnbound(destination), "Nether not enrolled");
        return TeleportService.prepareWindow(destination, nether).thenAcceptAsync(result -> {
            require(result.ok(), result.message());
            var at = RebaseEngine.of(server).frameOf(destination).state().project(nether);
            aperture(destination, BlockPos.ofFloored(at.x(), at.y(), at.z()));
            require(player.getServerWorld() == from && remote.equals(TeleportService.position(player)), "Entry moved");
            aperture(from, player.getBlockPos());
            enterPortal(player, false);
        }, server);
    }

    private static void enterPortal(ServerPlayerEntity player, boolean returning) {
        var world = player.getServerWorld();
        require(world.getBlockState(player.getBlockPos()).isOf(Blocks.NETHER_PORTAL), "Missing portal aperture");
        player.moveToWorld(world.getServer().getWorld(returning ? World.OVERWORLD : World.NETHER));
    }

    private CompletableFuture<Void> detachArena(ServerPlayerEntity player) {
        var server = player.getServer();
        var end = server.getWorld(World.END);
        require(RebaseEngine.isUnbound(end) && end.getEnderDragonFight() != null, "Native End controller missing");
        // Only in the disposable test world. The vanilla controller exposes its live
        // list, so distinguish this arena from both a new seed and the bundled End.
        var live = end.getEnderDragonFight().toData().gateways().orElseThrow();
        require(live.size() == 20, "Expected fresh gateway order");
        Collections.swap(live, 0, 1);
        gateways = List.copyOf(live);
        return TeleportService.prepareWindow(end, farEnd).thenAcceptAsync(result -> {
            require(result.ok(), result.message());
            checkDormant(end);
            Unbound.LOGGER.info("UNBOUND_PRIMARY native End detached");
        }, server);
    }

    private void checkDormant(ServerWorld end) {
        var server = end.getServer();
        require(RebaseEngine.of(server).frameOf(end).state().equals(TeleportService.centeredFrame(farEnd))
                && end.getEnderDragonFight() == null, "Native End arena active or frame lost");
        require(gateways.equals(server.getSaveProperties().getDragonFight().gateways().orElseThrow()),
                "Native gateway order lost");
    }

    private void tick(MinecraftClient game) {
        if (step < 0) return;
        try {
            if (work != null) {
                if (!work.isDone()) return;
                var result = work.join();
                if (result instanceof TeleportService.Result travel) require(travel.ok(), travel.message());
                work = null;
            }
            switch (step) {
                case 0 -> {
                    if (!(game.currentScreen instanceof TitleScreen) || game.getOverlay() != null) return;
                    require(!game.getLevelStorage().levelExists(FOLDER), "Expected fresh test folder");
                    game.options.pauseOnLostFocus = false;
                    game.createIntegratedServerLoader().createAndStart(FOLDER,
                            new LevelInfo(FOLDER, GameMode.SURVIVAL, false, Difficulty.NORMAL, true, new GameRules(), DataConfiguration.SAFE_MODE),
                            new GeneratorOptions(0L, true, false), registries -> WorldPresets.createDemoOptions(registries).with(registries,
                                    new NoiseChunkGenerator(MultiNoiseBiomeSource.create(registries.getWrapperOrThrow(
                                            RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)),
                                            registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.OVERWORLD))));
                }
                case 1 -> {
                    if (!rendered(game, null)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        var world = player.getServerWorld();
                        var nativeSpawn = world.getLevelProperties();
                        spawn = GameplayAnchors.worldSpawn(world);
                        var pos = new BlockPos(nativeSpawn.getSpawnX(), nativeSpawn.getSpawnY(), nativeSpawn.getSpawnZ());
                        require(spawn.position().equals(GameplayAnchors.position(world, pos))
                                && LogicalWorldSpawn.projected(world).orElseThrow().equals(pos), "Wrong initial spawn");
                        require(player.isAlive() && player.changeGameMode(GameMode.SPECTATOR), "Expected living survival player");
                        origin = TeleportService.position(player);
                        Unbound.LOGGER.info("UNBOUND_PRIMARY spawn verified");
                        return TeleportService.teleport(player, remote);
                    }).thenCompose(f -> f);
                }
                case 2 -> {
                    if (!rendered(game, remote)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        checkRemote(player, true);
                        return detachArena(player);
                    }).thenCompose(f -> f);
                }
                case 3 -> {
                    if (!game.world.getBlockState(game.player.getBlockPos().down()).isOf(Blocks.EMERALD_BLOCK)) return;
                    Unbound.LOGGER.info("UNBOUND_PRIMARY remote edit rendered");
                    var server = game.getServer();
                    game.world.disconnect();
                    game.disconnect();
                    require(!server.getThread().isAlive() && UnboundClient.logicalPosition() == null, "Session still active");
                    game.setScreen(new TitleScreen());
                }
                case 4 -> {
                    if (!(game.currentScreen instanceof TitleScreen) || game.getOverlay() != null) return;
                    require(game.getLevelStorage().levelExists(FOLDER), "Missing primary save");
                    game.createIntegratedServerLoader().start(game.currentScreen, FOLDER);
                }
                case 5 -> {
                    if (game.currentScreen instanceof BackupPromptScreen screen) {
                        require(!prompt && screen.getTitle().equals(Text.translatable("selectWorld.backupQuestion.experimental")),
                                "Unexpected prompt");
                        prompt = true;
                        ClipboardReplay.click(screen, Text.translatable("selectWorld.backupJoinConfirmButton").getString());
                        return;
                    }
                    if (!rendered(game, remote) || !game.world.getBlockState(game.player.getBlockPos().down()).isOf(Blocks.EMERALD_BLOCK)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        checkRemote(player, false);
                        Unbound.LOGGER.info("UNBOUND_PRIMARY remote restart verified");
                        checkDormant(player.getServer().getWorld(World.END));
                        Unbound.LOGGER.info("UNBOUND_PRIMARY native End dormant restart verified");
                        return linkedPair(player);
                    }).thenCompose(f -> f);
                }
                case 6 -> {
                    if (!rendered(game, nether)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game, World.NETHER);
                        require(nether.equals(TeleportService.position(player))
                                && remote.equals(GameplayAnchors.travel(player).netherEntry()), "Wrong Nether arrival");
                        Unbound.LOGGER.info("UNBOUND_PRIMARY native Nether entry verified");
                        enterPortal(player, true);
                    });
                }
                case 7 -> {
                    if (!rendered(game, remote)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        require(remote.equals(TeleportService.position(player))
                                && player.getServerWorld().getBlockState(player.getBlockPos()).isOf(Blocks.NETHER_PORTAL)
                                && GameplayAnchors.travel(player).netherEntry() == null, "Wrong Nether return");
                        Unbound.LOGGER.info("UNBOUND_PRIMARY native Nether return verified");
                        return TeleportService.teleport(player, origin);
                    }).thenCompose(f -> f);
                }
                case 8 -> {
                    if (!rendered(game, origin)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        var world = player.getServerWorld();
                        require(origin.equals(TeleportService.position(player)) && spawn.equals(GameplayAnchors.worldSpawn(world))
                                && LogicalWorldSpawn.projected(world).isPresent(), "Return drifted");
                        return enterArena(player);
                    }).thenCompose(f -> f);
                }
                case 9 -> {
                    if (!rendered(game, arena)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game, World.END);
                        var end = player.getServerWorld();
                        require(arena.equals(TeleportService.position(player))
                                && end.getBlockState(player.getBlockPos().down()).isOf(Blocks.OBSIDIAN)
                                && RebaseEngine.of(player.getServer()).frameOf(end).state().isZero()
                                && gateways.equals(end.getEnderDragonFight().toData().gateways().orElseThrow()),
                                "Wrong End platform or fight state");
                        Unbound.LOGGER.info("UNBOUND_PRIMARY native End entry verified");
                        creditsPlayer = player;
                        player.moveToWorld(player.getServer().getOverworld());
                        require(player.notInAnyWorld, "Expected credits to retain the player");
                    });
                }
                case 10 -> {
                    if (!(game.currentScreen instanceof CreditsScreen credits)) return;
                    credits.close();
                    Unbound.LOGGER.info("UNBOUND_PRIMARY native credits closed");
                }
                case 11 -> {
                    if (!rendered(game, null)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        var world = player.getServerWorld();
                        require(player != creditsPlayer && !player.notInAnyWorld && player.isAlive()
                                && player.getUuid().equals(creditsPlayer.getUuid())
                                && spawn.equals(GameplayAnchors.worldSpawn(world))
                                && player.getBlockPos().equals(LogicalWorldSpawn.projected(world).orElseThrow()),
                                "Credits failed to restore the player at native spawn");
                        creditsPlayer = null;
                        Unbound.LOGGER.info("UNBOUND_PRIMARY native End return verified");
                        var server = player.getServer();
                        var end = server.getWorld(World.END);
                        return TeleportService.prepareWindow(end, farEnd).thenComposeAsync(result -> {
                            require(result.ok(), result.message());
                            checkDormant(end);
                            require(end.getEntity(dragon) == null, "Original dragon stayed resident");
                            Unbound.LOGGER.info("UNBOUND_PRIMARY live dragon unloaded");
                            return enterArena(player);
                        }, server);
                    }).thenCompose(f -> f);
                }
                case 12 -> {
                    if (!rendered(game, arena)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game, World.END);
                        require(arena.equals(TeleportService.position(player)), "Second End entry drifted");
                        creditsPlayer = player;
                        player.moveToWorld(player.getServer().getOverworld());
                        require(player.notInAnyWorld, "Expected final native acknowledgement");
                    });
                }
                case 13 -> {
                    require(!(game.currentScreen instanceof CreditsScreen), "Repeated credits");
                    if (!rendered(game, null)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        require(player != creditsPlayer && !player.notInAnyWorld && player.isAlive()
                                && player.getUuid().equals(creditsPlayer.getUuid())
                                && player.getBlockPos().equals(LogicalWorldSpawn.projected(player.getServerWorld()).orElseThrow()),
                                "Second native return failed");
                        creditsPlayer = null;
                        Unbound.LOGGER.info("UNBOUND_PRIMARY second End return verified");
                    });
                }
                case 14 -> { finish(game, "PASS primary spawn, remote edit, exact restart, Nether round trip, End fight, credits and return"); return; }
            }
            Unbound.LOGGER.info("UNBOUND_PRIMARY step {}", ++step);
        } catch (RuntimeException failure) {
            Unbound.LOGGER.error("Primary replay failed", failure);
            finish(game, "FAIL step=" + step + " " + failure);
        }
    }

    private void finish(MinecraftClient game, String result) {
        step = -1;
        Unbound.LOGGER.info("UNBOUND_PRIMARY {}", result);
        try { AtomicFiles.write(game.runDirectory.toPath().resolve("primary-result.txt"), result + "\n"); }
        catch (IOException error) { Unbound.LOGGER.error("Cannot write primary result", error); }
        game.scheduleStop();
    }
}
