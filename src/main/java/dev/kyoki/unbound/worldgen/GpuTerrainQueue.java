package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;

/** A bounded queue per running server. Its driver thread owns the device and all native waits. */
final class GpuTerrainQueue {
    private static final Map<MinecraftServer, GpuTerrainQueue> RUNNING = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(Runtime.getRuntime().availableProcessors()), request -> {
                var thread = new Thread(request, "UNBOUND terrain compute");
                thread.setDaemon(true);
                return thread;
            }) {
        @Override protected void terminated() { closeDevice(); }
    };
    private GpuTerrainDevice device;
    private volatile boolean unavailable;

    static CompletableFuture<VerticalTerrain.Sample[]> sample(MinecraftServer server, Supplier<VerticalTerrain.Grid> request) {
        if (!Boolean.parseBoolean(System.getProperty("unbound.terrain.gpu", "true"))) return CompletableFuture.completedFuture(null);
        var owner = RUNNING.computeIfAbsent(server, ignored -> new GpuTerrainQueue());
        if (owner.unavailable) return CompletableFuture.completedFuture(null);
        try { return CompletableFuture.supplyAsync(() -> owner.compute(request), owner.worker); }
        // Native workers retain their scalar inputs and can make progress when the GPU queue is occupied.
        catch (RejectedExecutionException busyOrStopped) { return CompletableFuture.completedFuture(null); }
    }

    static void retire(MinecraftServer server) {
        var owner = RUNNING.remove(server);
        if (owner != null) owner.worker.shutdown();
    }

    private VerticalTerrain.Sample[] compute(Supplier<VerticalTerrain.Grid> request) {
        if (unavailable) return null;
        var grid = request.get();
        try {
            boolean first = device == null;
            if (first) device = GpuTerrainDevice.open();
            var values = device.sample(grid);
            if (first) Unbound.LOGGER.info("GPU terrain grid completed on {} ({} points)", device.name(), values.length);
            return values;
        } catch (IOException | RuntimeException | LinkageError unavailableDevice) {
            unavailable = true;
            closeDevice();
            Unbound.LOGGER.warn("GPU terrain unavailable, using the exact Java generator: {}", unavailableDevice.toString());
            return null;
        }
    }

    private void closeDevice() {
        if (device != null) {
            device.close();
            device = null;
        }
    }
}
