package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;

/** A bounded queue per running server. Its driver thread owns the device and all native waits. */
final class GpuTerrainQueue {
    private static final Map<MinecraftServer, GpuTerrainQueue> RUNNING = new ConcurrentHashMap<>();
    private record Request(Supplier<VerticalTerrain.Grid> grid, CompletableFuture<VerticalTerrain.Sample[]> result) { }
    private final ArrayBlockingQueue<Request> pending = new ArrayBlockingQueue<>(Runtime.getRuntime().availableProcessors());
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), request -> {
                var thread = new Thread(request, "UNBOUND terrain compute");
                thread.setDaemon(true);
                return thread;
            }) {
        @Override protected void terminated() { closeDevice(); }
    };
    private GpuTerrainDevice device;
    private boolean draining, retired;
    private volatile boolean unavailable;

    static CompletableFuture<VerticalTerrain.Sample[]> sample(MinecraftServer server, Supplier<VerticalTerrain.Grid> request) {
        if (!Boolean.parseBoolean(System.getProperty("unbound.terrain.gpu", "true"))) return CompletableFuture.completedFuture(null);
        return RUNNING.computeIfAbsent(server, ignored -> new GpuTerrainQueue()).offer(request);
    }

    private synchronized CompletableFuture<VerticalTerrain.Sample[]> offer(Supplier<VerticalTerrain.Grid> grid) {
        if (unavailable || retired) return CompletableFuture.completedFuture(null);
        var result = new CompletableFuture<VerticalTerrain.Sample[]>();
        // At saturation, native workers can continue using the immutable scalar inputs.
        if (!pending.offer(new Request(grid, result))) return CompletableFuture.completedFuture(null);
        if (!draining) {
            draining = true;
            worker.execute(this::drain);
        }
        return result;
    }

    private void drain() {
        var batch = new ArrayList<Request>();
        while (true) {
            synchronized (this) {
                pending.drainTo(batch);
                if (batch.isEmpty()) {
                    draining = false;
                    return;
                }
            }
            // Dispatch everything already waiting in one submission without delaying the first job.
            compute(batch);
            batch.clear();
        }
    }

    private void compute(ArrayList<Request> batch) {
        if (!unavailable) {
            var active = new ArrayList<Request>();
            var grids = new ArrayList<VerticalTerrain.Grid>();
            for (var request : batch) {
                if (request.result().isCancelled()) continue;
                try {
                    grids.add(request.grid().get());
                    active.add(request);
                } catch (RuntimeException e) {
                    request.result().completeExceptionally(e);
                }
            }
            if (grids.isEmpty()) return;
            try {
                boolean first = device == null;
                if (first) device = GpuTerrainDevice.open();
                var values = device.sample(grids);
                if (first) Unbound.LOGGER.info("GPU terrain grid completed on {} ({} points, {} columns)",
                        device.name(), values[0].length, values.length);
                for (int i = 0; i < active.size(); i++) active.get(i).result().complete(values[i]);
                return;
            } catch (IOException | RuntimeException | LinkageError unavailableDevice) {
                unavailable = true;
                closeDevice();
                Unbound.LOGGER.warn("GPU terrain unavailable, using the exact Java generator: {}", unavailableDevice.toString());
            }
        }
        for (var request : batch) request.result().complete(null);
    }

    static void retire(MinecraftServer server) {
        var owner = RUNNING.remove(server);
        if (owner != null) owner.shutdown();
    }

    private synchronized void shutdown() {
        retired = true;
        worker.shutdown();
    }

    private void closeDevice() {
        if (device != null) {
            device.close();
            device = null;
        }
    }
}
