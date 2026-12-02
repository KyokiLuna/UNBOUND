package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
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
    private static final int WAITING_LIMIT = Runtime.getRuntime().availableProcessors();
    // Retain the old worst case: one full dispatch and one full waiting queue.
    private static final int REQUEST_LIMIT = 2 * WAITING_LIMIT;
    private record Batch(List<Request> requests, GpuTerrainDevice.Submission submission) { }
    private record Request(Supplier<VerticalTerrain.Grid> grid, CompletableFuture<VerticalTerrain.Sample[]> result) { }
    private final ArrayBlockingQueue<Request> pending = new ArrayBlockingQueue<>(WAITING_LIMIT);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), request -> {
                var thread = new Thread(request, "UNBOUND terrain compute");
                thread.setDaemon(true);
                return thread;
            }) {
        @Override protected void terminated() { closeDevice(); }
    };
    private GpuTerrainDevice device;
    private boolean draining, retired, reportedCompletion, reportedPipeline;
    private int outstanding;
    private volatile boolean unavailable;

    static CompletableFuture<VerticalTerrain.Sample[]> sample(MinecraftServer server, Supplier<VerticalTerrain.Grid> request) {
        if (!Boolean.parseBoolean(System.getProperty("unbound.terrain.gpu", "true"))) return CompletableFuture.completedFuture(null);
        var owner = RUNNING.compute(server, (key, current) -> {
            if (current != null || !server.isRunning()) return current;
            return new GpuTerrainQueue();
        });
        return owner == null ? CompletableFuture.completedFuture(null) : owner.offer(request);
    }

    private synchronized CompletableFuture<VerticalTerrain.Sample[]> offer(Supplier<VerticalTerrain.Grid> grid) {
        if (unavailable || retired || outstanding >= REQUEST_LIMIT) return CompletableFuture.completedFuture(null);
        var result = new CompletableFuture<VerticalTerrain.Sample[]>();
        // At saturation, native workers can continue using the immutable scalar inputs.
        if (!pending.offer(new Request(grid, result))) return CompletableFuture.completedFuture(null);
        outstanding++;
        if (!draining) {
            draining = true;
            worker.execute(this::drain);
        }
        return result;
    }

    private void drain() {
        Batch older = null;
        var waiting = new ArrayList<Request>();
        while (true) {
            synchronized (this) {
                pending.drainTo(waiting);
                if (waiting.isEmpty() && older == null) {
                    draining = false;
                    return;
                }
            }
            try {
                // Submit the next available batch on the other buffer before waiting for older
                // results. A lone request takes the direct path without a batching delay.
                Batch next = submit(waiting);
                if (older != null) {
                    if (next != null && !reportedPipeline) {
                        Unbound.LOGGER.info("GPU terrain pipelined two batches ({} and {} columns)",
                                older.requests().size(), next.requests().size());
                        reportedPipeline = true;
                    }
                    completed(older.requests(), device.collect(older.submission()));
                }
                older = next;
            } catch (IOException | RuntimeException | LinkageError unavailableDevice) {
                unavailable = true;
                if (older != null) completed(older.requests(), null);
                synchronized (this) { pending.drainTo(waiting); }
                completed(waiting, null);
                older = null;
                closeDevice();
                Unbound.LOGGER.warn("GPU terrain unavailable, using the exact Java generator: {}", unavailableDevice.toString());
            }
            waiting.clear();
        }
    }

    private Batch submit(ArrayList<Request> waiting) throws IOException {
        if (unavailable) {
            completed(waiting, null);
            return null;
        }
        var grids = new ArrayList<VerticalTerrain.Grid>(waiting.size());
        for (var iterator = waiting.iterator(); iterator.hasNext();) {
            var request = iterator.next();
            if (request.result().isCancelled()) {
                iterator.remove();
                released(1);
                continue;
            }
            try {
                grids.add(request.grid().get());
            } catch (RuntimeException failure) {
                iterator.remove();
                released(1);
                request.result().completeExceptionally(failure);
            }
        }
        if (grids.isEmpty()) return null;
        if (device == null) device = GpuTerrainDevice.open();
        return new Batch(List.copyOf(waiting), device.submit(grids));
    }

    private void completed(List<Request> requests, VerticalTerrain.Sample[][] values) {
        released(requests.size());
        if (values != null && !reportedCompletion) {
            Unbound.LOGGER.info("GPU terrain grid completed on {} ({} points, {} columns)",
                    device.name(), values[0].length, values.length);
            reportedCompletion = true;
        }
        for (int i = 0; i < requests.size(); i++) requests.get(i).result().complete(values == null ? null : values[i]);
    }

    private synchronized void released(int count) { outstanding -= count; }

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
