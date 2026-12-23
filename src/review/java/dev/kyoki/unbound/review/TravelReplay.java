package dev.kyoki.unbound.review;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.client.UnboundClient;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

/** Opt-in integrated-server replay. Send commands over the actual connection and observe the
 * authoritative destination, HUD and terrain. GameTest's accelerated clock cannot measure TPS. */
final class TravelReplay {
    private static final String NAME = "UNBOUND-Travel-Replay";
    private static final SpaceId SPACE = new SpaceId(PortalTravel.OVERWORLD.getValue().toString());
    private enum Stage { BOOT, SPAWN, BEFORE, TRAVEL, AFTER, NATIVE, EXPLORE, DONE }
    private record Tick(Stage stage, int index, long elapsed, long work) { }
    private final ArrayList<Tick> ticks = new ArrayList<>();
    private volatile Stage stage = Stage.BOOT;
    private final AtomicIntegerArray counts = new AtomicIntegerArray(Stage.values().length);
    private volatile GameplayPosition serverPosition;
    private long start = System.nanoTime();
    private long progress = start;
    private boolean staged;
    private MapAltitudeReplay mapReplay;
    private volatile boolean serverFlying;
    private boolean previousPause;
    private double initialX, initialZ;

    private final PlaytestTiming timing;

    TravelReplay(PlaytestTiming timing) { this.timing = timing; }

    void register() {
        ServerTickEvents.START_SERVER_TICK.register(this::sample);
        ClientTickEvents.END_CLIENT_TICK.register(this::advance);
    }

    // The native tally is written at the end of MinecraftServer.tick, after the world callbacks.
    private long previous;
    private Stage measured;
    private int previousIndex;
    private void sample(MinecraftServer server) {
        if (stage == Stage.DONE || !NAME.equals(server.getSaveProperties().getLevelName())) return;
        long now = System.nanoTime();
        int index = server.getTicks();
        if (previous != 0 && index == previousIndex + 1) {
            synchronized (ticks) {
                // Fabric fires START after vanilla increments ticks, before tickWorlds.
                ticks.add(new Tick(measured, previousIndex, now - previous,
                        server.lastTickLengths[previousIndex % server.lastTickLengths.length]));
            }
            counts.incrementAndGet(measured.ordinal());
        }
        previousIndex = index;
        previous = now;
        measured = stage;
        var players = server.getPlayerManager().getPlayerList();
        if (players.isEmpty() || !players.get(0).getWorld().getRegistryKey().equals(PortalTravel.OVERWORLD)) {
            serverPosition = null;
            return;
        }
        var player = players.get(0);
        if (!staged && measured == Stage.SPAWN) {
            // Keep the player clear of the spawn floor. Ground contact cancels native creative flight.
            player.getAbilities().flying = true;
            player.setVelocity(0, 0, 0);
            player.sendAbilitiesUpdate();
            player.teleport(player.getServerWorld(), player.getX(), player.getY() + 6, player.getZ(), 0, 0);
            staged = true;
        }
        serverFlying = player.getAbilities().flying;
        if (measured == Stage.TRAVEL || measured == Stage.NATIVE)
            serverPosition = TeleportService.hasPending(player) ? null : TeleportService.position(player);
    }

    private boolean visible(MinecraftClient client) {
        return client.player != null && client.world != null && client.currentScreen == null
                && client.world.getRegistryKey().equals(PortalTravel.OVERWORLD)
                && client.worldRenderer.isRenderingReady(client.player.getBlockPos());
    }

    private boolean arrived(MinecraftClient client, int x) {
        var target = GameplayPosition.blocks(SPACE, ExactInteger.of(x), ExactInteger.of(60000), ExactInteger.ZERO);
        var hud = UnboundClient.logicalPosition();
        return target.equals(serverPosition) && hud != null && target.equals(hud.position())
                && visible(client) && client.player.getX() == x && client.player.getY() == 608 && client.player.getZ() == 0;
    }

    private void enter(Stage next) {
        long now = System.nanoTime();
        Unbound.LOGGER.info("UNBOUND_TRAVEL_REPLAY {} -> {} after {} ms ({} ticks)", stage, next,
                TimeUnit.NANOSECONDS.toMillis(now - start), counts.get(stage.ordinal()));
        start = now;
        if (timing != null) timing.stage(next.name());
        stage = next;
    }

    private void advance(MinecraftClient client) {
        if (stage == Stage.DONE) {
            if (mapReplay != null) mapReplay.advance(client);
            return;
        }
        if (System.nanoTime() - progress >= TimeUnit.SECONDS.toNanos(15)) {
            progress = System.nanoTime();
            Unbound.LOGGER.info("UNBOUND_TRAVEL_REPLAY {} ticks={} screen={} client={} flight={} visible={} server={}",
                    stage, counts.get(stage.ordinal()), client.currentScreen, client.player == null ? null : client.player.getPos(),
                    client.player != null && client.player.getAbilities().flying, visible(client), serverPosition);
        }
        if (System.nanoTime() - start > TimeUnit.MINUTES.toNanos(10)) {
            finish(client, "timeout in " + stage);
            return;
        }
        switch (stage) {
            case BOOT -> {
                if (!(client.currentScreen instanceof TitleScreen) || client.getOverlay() != null) return;
                if (client.getLevelStorage().levelExists(NAME)) throw new IllegalStateException("Use a fresh replay directory");
                previousPause = client.options.pauseOnLostFocus;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(8);
                client.options.getSimulationDistance().setValue(8);
                enter(Stage.SPAWN);
                client.createIntegratedServerLoader().createAndStart(NAME,
                        new LevelInfo(NAME, GameMode.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), DataConfiguration.SAFE_MODE),
                        new GeneratorOptions(0x554E424F554E44L, true, false), WorldPresets::createDemoOptions);
            }
            case SPAWN -> {
                if (visible(client) && serverFlying && client.player.getAbilities().flying && !client.player.isOnGround())
                    enter(Stage.BEFORE);
            }
            case BEFORE -> {
                if (counts.get(stage.ordinal()) < 200 || !visible(client)) return;
                if (!serverFlying || !client.player.getAbilities().flying || client.player.isOnGround()) {
                    finish(client, "lost flight before command");
                    return;
                }
                Unbound.LOGGER.info("UNBOUND_TRAVEL_REPLAY airborne at dispatch {}", client.player.getPos());
                enter(Stage.TRAVEL);
                client.player.networkHandler.sendChatCommand("unbound tp 0 60000 0");
            }
            case TRAVEL -> {
                if (arrived(client, 0)) enter(Stage.AFTER);
                else if (serverPosition != null && visible(client) && !client.player.getAbilities().flying
                        && client.player.getY() < 607) finish(client, "lost flight after travel: " + client.player.getPos());
            }
            case AFTER -> {
                if (counts.get(stage.ordinal()) < 200 || !visible(client)) return;
                if (!arrived(client, 0) || !serverFlying || !client.player.getAbilities().flying) {
                    finish(client, "could not hold exact destination in flight");
                    return;
                }
                enter(Stage.NATIVE);
                client.player.networkHandler.sendChatCommand("tp ~1 ~ ~");
            }
            case NATIVE -> {
                if (!arrived(client, 1)) return;
                initialX = client.player.getX();
                initialZ = client.player.getZ();
                enter(Stage.EXPLORE);
            }
            case EXPLORE -> {
                client.options.forwardKey.setPressed(true);
                if (counts.get(stage.ordinal()) < 400 || !visible(client)) return;
                double distance = Math.hypot(client.player.getX() - initialX, client.player.getZ() - initialZ);
                boolean moved = distance >= 64 && serverFlying && client.player.getAbilities().flying;
                finish(client, (moved ? "PASS" : "insufficient flight") + " distance=" + distance);
            }
        }
    }

    private void finish(MinecraftClient client, String verdict) {
        enter(Stage.DONE);
        client.options.forwardKey.setPressed(false);
        StringBuilder raw = new StringBuilder("stage,tick,interval_ns,work_ns\n");
        StringBuilder report = new StringBuilder(verdict).append('\n');
        synchronized (ticks) {
            for (var t : ticks) raw.append(t.stage).append(',').append(t.index).append(',').append(t.elapsed).append(',').append(t.work).append('\n');
            for (Stage s : Stage.values()) {
                long[] work = ticks.stream().filter(t -> t.stage == s).mapToLong(Tick::work).sorted().toArray();
                int n = work.length;
                if (n == 0) continue;
                long elapsed = ticks.stream().filter(t -> t.stage == s).mapToLong(Tick::elapsed).sum();
                report.append(String.format(Locale.ROOT, "%s n=%d elapsed=%.3fs tps=%.3f work_ms median=%.3f p95=%.3f max=%.3f%n",
                        s, n, elapsed / 1e9, n * 1e9 / elapsed, (work[n/2] + work[(n-1)/2]) / 2e6,
                        work[(int)Math.ceil(.95 * n) - 1] / 1e6, work[n-1] / 1e6));
            }
        }
        try {
            AtomicFiles.write(client.runDirectory.toPath().resolve("travel-ticks.csv"), raw.toString());
            AtomicFiles.write(client.runDirectory.toPath().resolve("travel-result.txt"), report.toString());
        } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
        Unbound.LOGGER.info("UNBOUND_TRAVEL_REPLAY {}", report);
        if (verdict.startsWith("PASS") && Boolean.getBoolean("unbound.perf.map")) mapReplay = new MapAltitudeReplay(client, previousPause);
        else {
            client.options.pauseOnLostFocus = previousPause;
            client.scheduleStop();
        }
    }
}
