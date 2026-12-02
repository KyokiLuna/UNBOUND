package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.chunk.ChunkStatus;
import org.junit.jupiter.api.Test;

class FeatureBarrierTest {
    @Test void onlyInitializeLightMergesThePrivateRecipientBeforeNativeWork() {
        new WorldgenSampling(31);
        for (ChunkStatus target : ChunkStatus.createOrderedList()) {
            assertEquals(target == ChunkStatus.INITIALIZE_LIGHT, FeatureBarrier.intercept(target));
            assertEquals(target == ChunkStatus.FEATURES, FeatureBarrier.interceptFeatures(target));
            assertEquals(target == ChunkStatus.STRUCTURE_REFERENCES, FeatureBarrier.interceptReferences(target));
        }
    }

    @Test void nativeDependenciesRemainAcyclicUnderTheActualVanillaStatusTable() {
        new WorldgenSampling(31);
        visit(ChunkStatus.FULL, new HashSet<>(), new HashSet<>());
        for (int distance = 0; distance <= ChunkStatus.FEATURES.getTaskMargin(); distance++)
            assertTrue(nativeRequired(ChunkStatus.FEATURES, distance).getIndex() < ChunkStatus.FEATURES.getIndex());
    }

    @Test void nativeRecursionGuardRestoresAfterExceptionsAndNestedCalls() {
        new WorldgenSampling(31);
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
        assertThrows(IllegalArgumentException.class, () -> FeatureBarrier.nativeTask(() -> {
            assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            FeatureBarrier.nativeTask(() -> { assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT)); return null; });
            assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            throw new IllegalArgumentException("test restoration");
        }));
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
    }

    @Test void capturedPrivateWorkFinishesInlineBeforeNativeInitializationWithoutWorkerDependencies() {
        var sampling = new WorldgenSampling(31);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        Thread worker = Thread.currentThread();
        var order = new java.util.ArrayList<String>();
        var result = FeatureBarrier.initializeCaptured(context, () -> {
            assertSame(worker, Thread.currentThread());
            assertSame(context, GenerationContext.current());
            assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            order.add("private merge");
        }, () -> {
            assertSame(worker, Thread.currentThread());
            assertSame(context, GenerationContext.current());
            assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            order.add("native initialize");
            return java.util.concurrent.CompletableFuture.completedFuture("ready");
        });
        assertEquals("ready", result.join());
        assertEquals(java.util.List.of("private merge", "native initialize"), order);
        assertNull(GenerationContext.current());
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
        var failure = new IllegalStateException("private feature failure");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> FeatureBarrier.initializeCaptured(context,
                () -> { throw failure; }, () -> { fail("failed private terrain must not initialize native lighting"); return null; })));
        assertNull(GenerationContext.current());
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
    }

    @Test void featureRootCapturesContextBeforeAdmissionAndRestoresNativeReentryAfterFailure() {
        var sampling = new WorldgenSampling(31);
        var captured = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var later = sampling.logical.context(new dev.kyoki.unbound.frame.FrameState(captured.frame().origin(), java.math.BigInteger.ONE));
        var queued = new java.util.ArrayList<Runnable>();
        var nativeResult = new CompletableFuture<String>();
        var result = FeatureBarrier.generateCaptured(captured, queued::add, () -> {
            assertSame(captured, GenerationContext.current());
            assertFalse(FeatureBarrier.interceptFeatures(ChunkStatus.FEATURES), "native FEATURES reentry must execute once without resubmission");
            return nativeResult;
        });
        assertFalse(result.isDone()); assertEquals(1, queued.size());
        later.run(() -> {
            queued.remove(0).run();
            assertSame(later, GenerationContext.current());
            assertTrue(FeatureBarrier.interceptFeatures(ChunkStatus.FEATURES));
        });
        assertFalse(result.isDone(), "the returned stage must retain native completion");
        nativeResult.complete("native status finished");
        assertEquals("native status finished", result.join());
        assertNull(GenerationContext.current());

        var failure = new IllegalStateException("native feature failure");
        var failed = FeatureBarrier.generateCaptured(captured, queued::add, () -> {
            assertSame(captured, GenerationContext.current());
            assertFalse(FeatureBarrier.interceptFeatures(ChunkStatus.FEATURES));
            throw failure;
        });
        later.run(() -> {
            queued.remove(0).run();
            assertSame(later, GenerationContext.current());
            assertTrue(FeatureBarrier.interceptFeatures(ChunkStatus.FEATURES));
        });
        assertSame(failure, assertThrows(CompletionException.class, failed::join).getCause());
        assertNull(GenerationContext.current());
    }

    @Test void independentFeatureRootsRunConcurrentlyWithTheirDescendingDependenciesInline() throws Exception {
        var sampling = new WorldgenSampling(31);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var stages = new GenerationStageWork();
        var admitted = new CountDownLatch(2);
        var workers = Executors.newFixedThreadPool(2);
        Thread actor = Thread.currentThread();
        try {
            var first = FeatureBarrier.generateCaptured(context, workers, () -> featureRoot(stages, 1, admitted, context, actor));
            var second = FeatureBarrier.generateCaptured(context, workers, () -> featureRoot(stages, 2, admitted, context, actor));
            assertEquals(11, first.get(5, TimeUnit.SECONDS));
            assertEquals(12, second.get(5, TimeUnit.SECONDS));
            assertEquals(0, stages.inFlightCount());
            assertNull(GenerationContext.current());
        } finally {
            workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void queuedLightMergeRetainsTheNativeInitializationFutureAndCapturedContext() {
        var sampling = new WorldgenSampling(31);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var queued = new java.util.ArrayList<Runnable>();
        var order = new java.util.ArrayList<String>();
        var nativeResult = new CompletableFuture<String>();
        var result = FeatureBarrier.generateCaptured(context, queued::add,
                () -> FeatureBarrier.initializeCaptured(context, () -> {
                    assertSame(context, GenerationContext.current());
                    order.add("private merge");
                }, () -> {
                    assertSame(context, GenerationContext.current());
                    assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
                    order.add("native initialize");
                    return nativeResult;
                }));
        assertTrue(order.isEmpty(), "the chunk-priority actor returns without performing the private merge");
        queued.remove(0).run();
        assertEquals(java.util.List.of("private merge", "native initialize"), order);
        assertFalse(result.isDone(), "private completion alone cannot publish the native light stage");
        assertNull(GenerationContext.current());
        assertTrue(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
        nativeResult.complete("native light ready");
        assertEquals("native light ready", result.join());
    }

    @Test void pendingTerrainReleasesTheWorkerAndQueuesApplicationAfterGpuCompletion() {
        var sampling = new WorldgenSampling(31);
        var captured = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var workers = new java.util.ArrayDeque<Runnable>();
        var gpu = new CompletableFuture<VerticalTerrain.Sample[]>();
        var light = new CompletableFuture<String>();
        var points = new VerticalTerrain.Sample[]{new VerticalTerrain.Sample(0.1, 0.2, 0.3, 0.4)};
        var result = FeatureBarrier.initializeAfterTerrain(captured, workers::add, gpu, actual -> {
            assertSame(captured, GenerationContext.current());
            assertSame(points, actual);
        }, () -> {
            assertSame(captured, GenerationContext.current());
            assertFalse(FeatureBarrier.intercept(ChunkStatus.INITIALIZE_LIGHT));
            return light;
        });
        assertFalse(result.isDone());
        assertTrue(workers.isEmpty(), "GPU-pending terrain must hold no native worker task");
        gpu.complete(points);
        assertEquals(1, workers.size(), "the GPU producer must queue native terrain application");
        assertNull(GenerationContext.current());
        workers.remove().run();
        assertFalse(result.isDone(), "terrain completion still waits for native light initialization");
        light.complete("complete");
        assertEquals("complete", result.join());
        assertNull(GenerationContext.current());
    }

    private static CompletableFuture<Integer> featureRoot(GenerationStageWork stages, long key, CountDownLatch admitted,
            GenerationContext context, Thread actor) {
        Thread worker = Thread.currentThread();
        assertNotSame(actor, worker); assertSame(context, GenerationContext.current());
        assertFalse(FeatureBarrier.interceptFeatures(ChunkStatus.FEATURES));
        int result = stages.get(GenerationStageWork.Stage.FEATURES, key, () -> {
            admitted.countDown();
            try { assertTrue(admitted.await(5, TimeUnit.SECONDS), "both roots must progress before either completes"); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
            return stages.get(GenerationStageWork.Stage.CARVERS, key, () ->
                    stages.get(GenerationStageWork.Stage.BIOMES, key, () ->
                            stages.get(GenerationStageWork.Stage.STARTS, key, () -> {
                                assertSame(worker, Thread.currentThread());
                                assertSame(context, GenerationContext.current());
                                return Math.toIntExact(key) + 10;
                            })));
        });
        return CompletableFuture.completedFuture(result);
    }

    private static void visit(ChunkStatus target, Set<ChunkStatus> active, Set<ChunkStatus> seen) {
        if (target == ChunkStatus.EMPTY || seen.contains(target)) return;
        assertTrue(active.add(target), "cycle at " + target);
        for (int distance = 0; distance <= target.getTaskMargin(); distance++) {
            ChunkStatus required = nativeRequired(target, distance);
            assertTrue(required.getIndex() < target.getIndex(), "dependency must precede " + target);
            visit(required, active, seen);
        }
        active.remove(target); seen.add(target);
    }

    private static ChunkStatus nativeRequired(ChunkStatus target, int distance) {
        return distance == 0 ? target.getPrevious()
                : ChunkStatus.byDistanceFromFull(ChunkStatus.getDistanceFromFull(target) + distance);
    }
}
