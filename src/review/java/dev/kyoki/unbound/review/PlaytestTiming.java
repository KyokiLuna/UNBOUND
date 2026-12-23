package dev.kyoki.unbound.review;

import dev.kyoki.unbound.Unbound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.server.MinecraftServer;

/** Optional human-session observations. No production hooks or parity measurements. */
final class PlaytestTiming {
    // Client writes, integrated server reads. Odd epochs are paused. A pause and
    // resume can both occur between two server ticks (IntegratedServer.tick).
    private volatile int epoch;
    private long lastView;
    private final StringBuilder batch = new StringBuilder(768);
    private int size, priorIndex, priorEpoch, session;
    private long priorStart;

    void register() {
        ClientTickEvents.END_CLIENT_TICK.register(this::client);
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            priorStart = 0;
            Unbound.LOGGER.info("UNBOUND_PLAY_SERVER {}", ++session);
        });
        ServerTickEvents.START_SERVER_TICK.register(this::server);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> flush());
    }

    private void client(MinecraftClient client) {
        boolean paused = client.isPaused();
        boolean changed = paused != ((epoch & 1) != 0);
        if (changed) epoch++;
        long now = System.nanoTime();
        if (changed || client.world != null && now - lastView >= 1_000_000_000L) {
            lastView = now;
            Unbound.LOGGER.info("UNBOUND_PLAY_VIEW {} {} {} {} {}", System.currentTimeMillis(),
                    epoch, client.getCurrentFps(), client.options.getViewDistance().getValue(),
                    client.options.getSimulationDistance().getValue());
        }
    }

    private void server(MinecraftServer server) {
        int current = epoch;
        long now = System.nanoTime();
        int index = server.getTicks();
        if (priorStart != 0 && index != priorIndex + 1) flush();
        if (priorStart != 0 && index == priorIndex + 1) {
            if (size == 0) batch.append(priorIndex);
            // Preserve long dispatch gaps. Only observed pause crossings are excluded.
            int span = current == priorEpoch && (current & 1) == 0 ? current : -1;
            batch.append(' ').append(span).append(',').append(now - priorStart)
                    .append(',').append(server.lastTickLengths[Math.floorMod(priorIndex, server.lastTickLengths.length)]);
            if (++size == 20) flush();
        }
        priorEpoch = current;
        priorStart = now;
        priorIndex = index;
    }

    private void flush() {
        if (size == 0) return;
        Unbound.LOGGER.info("UNBOUND_PLAY_TICKS {}", batch.toString());
        batch.setLength(0);
        size = 0;
    }
}
