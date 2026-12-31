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
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.BackupPromptScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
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
    private GameplayAnchors.Anchor spawn;
    private GameplayPosition origin;
    private CompletableFuture<?> work;
    private int step;
    private boolean prompt;

    void register() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private boolean rendered(MinecraftClient game, GameplayPosition expected) {
        if (game.currentScreen != null || game.getOverlay() != null || game.player == null || game.world == null) return false;
        require(game.world.getRegistryKey() == World.OVERWORLD
                && game.world.getHeight() == 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, "Wrong client world or height");
        var hud = UnboundClient.logicalPosition();
        return hud != null && (expected == null || expected.equals(hud.position()))
                && game.worldRenderer.isRenderingReady(game.player.getBlockPos());
    }

    private static ServerPlayerEntity checked(MinecraftClient game) {
        var server = game.getServer();
        var player = server.getPlayerManager().getPlayerList().get(0);
        var world = server.getOverworld();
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
                    work = game.getServer().submit(() -> checkRemote(checked(game), true));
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
                        return TeleportService.teleport(player, origin);
                    }).thenCompose(f -> f);
                }
                case 6 -> {
                    if (!rendered(game, origin)) return;
                    work = game.getServer().submit(() -> {
                        var player = checked(game);
                        var world = player.getServerWorld();
                        require(origin.equals(TeleportService.position(player)) && spawn.equals(GameplayAnchors.worldSpawn(world))
                                && LogicalWorldSpawn.projected(world).isPresent(), "Return drifted");
                    });
                }
                case 7 -> { finish(game, "PASS primary spawn, remote edit, exact restart and return"); return; }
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
