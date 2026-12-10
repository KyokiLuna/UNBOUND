package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.io.IOException;
import java.util.ArrayDeque;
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
import net.minecraft.util.math.ChunkPos;

/** A bounded queue per running server. Its driver thread owns the device and all native waits. */
final class GpuTerrainQueue {
    private static final Map<MinecraftServer, GpuTerrainQueue> RUNNING = new ConcurrentHashMap<>();
    private static final int WAITING_LIMIT = Runtime.getRuntime().availableProcessors();
    // Submitted, waiting and collected-but-unconsumed results share the same permits.
    private static final int REQUEST_LIMIT = 2 * WAITING_LIMIT;
    private sealed interface Request permits VerticalRequest, NativeRequest {
        CompletableFuture<?> result();
    }
    private record VerticalRequest(Supplier<VerticalTerrain.Grid> grid,
                                   CompletableFuture<VerticalTerrain.Sample[]> result) implements Request { }
    private record NativeRequest(Supplier<NativeBaseNoiseHost.Tables> tables, GenerationContext context, ChunkPos source,
                                 CompletableFuture<NativeBaseNoiseHost.Grid> result,
                                 CompletableFuture<Void> consumed, CompletableFuture<Void> drained) implements Request { }
    private record Batch(int columns, Runnable collect, Runnable fallback) { }
    private final ArrayDeque<Request> pending = new ArrayDeque<>(WAITING_LIMIT);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), request -> {
                var thread = new Thread(request, "UNBOUND terrain compute");
                thread.setDaemon(true);
                return thread;
            }) {
        @Override protected void terminated() { closeDevice(); }
    };
    private GpuTerrainDevice device;
    private boolean draining, retired, reportedCompletion, reportedNativeCompletion, reportedPipeline;
    private int outstanding;
    private volatile boolean unavailable, nativeUnavailable;

    static CompletableFuture<VerticalTerrain.Sample[]> sample(MinecraftServer server, Supplier<VerticalTerrain.Grid> request) {
        var owner = owner(server);
        if (owner == null) return CompletableFuture.completedFuture(null);
        var result = new CompletableFuture<VerticalTerrain.Sample[]>();
        return owner.offer(new VerticalRequest(request, result)) ? result : CompletableFuture.completedFuture(null);
    }

    /** A rejected request owns no GPU permit or pending result. */
    static CompletableFuture<NativeBaseNoiseHost.Grid> sampleNative(MinecraftServer server,
            Supplier<NativeBaseNoiseHost.Tables> tables, GenerationContext context, ChunkPos source,
            CompletableFuture<Void> consumed, CompletableFuture<Void> drained) {
        if (!nativeEnabled()) return null;
        var owner = owner(server);
        if (owner == null) return null;
        var result = new CompletableFuture<NativeBaseNoiseHost.Grid>();
        return owner.offer(new NativeRequest(tables, context, source, result, consumed, drained)) ? result : null;
    }

    static boolean nativeEnabled() {
        return Boolean.parseBoolean(System.getProperty("unbound.terrain.gpu", "true"))
                && Boolean.parseBoolean(System.getProperty("unbound.terrain.gpu.native", "true"));
    }

    private static GpuTerrainQueue owner(MinecraftServer server) {
        if (!Boolean.parseBoolean(System.getProperty("unbound.terrain.gpu", "true"))) return null;
        return RUNNING.compute(server, (key, current) -> {
            if (current != null || !server.isRunning()) return current;
            return new GpuTerrainQueue();
        });
    }

    private synchronized boolean offer(Request request) {
        // At saturation, native workers can continue using the immutable scalar inputs.
        if (unavailable || retired || outstanding >= REQUEST_LIMIT || pending.size() >= WAITING_LIMIT) return false;
        // Leave room for extension terrain even when optional native requests are still being consumed.
        if (request instanceof NativeRequest && (nativeUnavailable || outstanding >= REQUEST_LIMIT - 1
                || pending.size() >= Math.max(1, WAITING_LIMIT - 1))) return false;
        pending.addLast(request);
        outstanding++;
        if (!draining) {
            draining = true;
            worker.execute(this::drain);
        }
        return true;
    }

    private void drain() {
        Batch older = null;
        var waiting = new ArrayList<Request>();
        while (true) {
            synchronized (this) {
                nextRequests(waiting);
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
                                older.columns(), next.columns());
                        reportedPipeline = true;
                    }
                    older.collect().run();
                }
                older = next;
            } catch (IOException | RuntimeException | LinkageError unavailableDevice) {
                unavailable = true;
                if (older != null) older.fallback().run();
                synchronized (this) {
                    waiting.addAll(pending);
                    pending.clear();
                }
                fallback(waiting);
                older = null;
                closeDevice();
                Unbound.LOGGER.warn("GPU terrain unavailable, using the exact Java generator: {}", unavailableDevice.toString());
            }
            waiting.clear();
        }
    }

    private void nextRequests(List<Request> next) {
        // Keep visible extension work moving when optional native callers share the queue.
        for (var iterator = pending.iterator(); iterator.hasNext();) {
            var request = iterator.next();
            if (request.result().isDone()) {
                iterator.remove();
                releaseWhenConsumed(request);
            } else if (request instanceof VerticalRequest) {
                next.add(request);
                iterator.remove();
            }
        }
        if (next.isEmpty() && !pending.isEmpty()) next.add(pending.removeFirst());
    }

    private Batch submit(List<Request> waiting) throws IOException {
        if (waiting.isEmpty()) return null;
        if (waiting.get(0) instanceof NativeRequest nativeRequest) return submitNative(waiting, nativeRequest);
        var requests = new ArrayList<VerticalRequest>(waiting.size());
        var grids = new ArrayList<VerticalTerrain.Grid>(waiting.size());
        for (var iterator = waiting.iterator(); iterator.hasNext();) {
            var request = (VerticalRequest)iterator.next();
            if (request.result().isDone()) {
                iterator.remove();
                released(1);
                continue;
            }
            try {
                grids.add(request.grid().get());
                requests.add(request);
            } catch (RuntimeException failure) {
                iterator.remove();
                released(1);
                request.result().completeExceptionally(failure);
            }
        }
        if (grids.isEmpty()) return null;
        if (device == null) device = GpuTerrainDevice.open();
        var submission = device.submit(grids);
        return new Batch(grids.size(), () -> completeVertical(requests, device.collect(submission)), () -> fallback(requests));
    }

    private Batch submitNative(List<Request> waiting, NativeRequest request) throws IOException {
        if (!request.result().isDone()) {
            if (device == null) device = GpuTerrainDevice.open();
            if (!device.supportsNativeBaseNoise()) nativeUnavailable = true;
            if (!nativeUnavailable && !request.result().isDone()) {
                NativeBaseNoiseHost.Job job;
                try {
                    var tables = request.tables().get();
                    job = tables == null ? null : device.prepareNative(tables, request.context(), request.source());
                } catch (RuntimeException failure) {
                    waiting.clear();
                    request.result().completeExceptionally(failure);
                    releaseWhenConsumed(request);
                    return null;
                }
                if (job != null && !request.result().isDone()) {
                    var submission = device.submitNative(job);
                    return new Batch(1, () -> completeNative(request, device.collectNative(submission)),
                            () -> fallback(List.of(request)));
                }
            }
        }
        waiting.clear();
        fallback(List.of(request));
        return null;
    }

    private void completeVertical(List<VerticalRequest> requests, VerticalTerrain.Sample[][] values) {
        released(requests.size());
        if (!reportedCompletion) {
            Unbound.LOGGER.info("GPU terrain grid completed on {} ({} points, {} columns)",
                    device.name(), values[0].length, values.length);
            reportedCompletion = true;
        }
        for (int i = 0; i < requests.size(); i++) requests.get(i).result().complete(values[i]);
    }

    private void completeNative(NativeRequest request, NativeBaseNoiseHost.Grid value) {
        if (request.result().complete(value) && value != null && !reportedNativeCompletion) {
            Unbound.LOGGER.info("GPU native noise grid delivered on {}", device.name());
            reportedNativeCompletion = true;
        }
        releaseWhenConsumed(request);
    }

    private void fallback(List<? extends Request> requests) {
        for (var request : requests) {
            request.result().complete(null);
            releaseWhenConsumed(request);
        }
    }

    private void releaseWhenConsumed(Request request) {
        if (request instanceof NativeRequest nativeRequest) {
            nativeRequest.consumed().whenComplete((ignored, failure) -> {
                released(1);
                nativeRequest.drained().complete(null);
            });
        } else {
            released(1);
        }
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
