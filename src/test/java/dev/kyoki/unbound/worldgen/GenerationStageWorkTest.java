package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class GenerationStageWorkTest {
    @Test void unrelatedColumnsComputeWithoutHoldingTheRegistryMonitor() throws Exception {
        var work = new GenerationStageWork();
        var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = CompletableFuture.supplyAsync(() -> work.get(GenerationStageWork.Stage.CARVERS, 1, () -> {
                started.countDown(); await(release); return "first";
            }), workers);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(work.running(GenerationStageWork.Stage.CARVERS, 1));
            assertFalse(work.running(GenerationStageWork.Stage.BIOMES, 1));
            assertFalse(work.running(GenerationStageWork.Stage.CARVERS, 2));
            var second = CompletableFuture.supplyAsync(() -> work.get(GenerationStageWork.Stage.CARVERS, 2, () -> "second"), workers);
            assertEquals("second", second.get(5, TimeUnit.SECONDS), "a stalled column cannot hold unrelated generation work");
            assertFalse(first.isDone()); release.countDown();
            assertEquals("first", first.get(5, TimeUnit.SECONDS));
            assertFalse(work.running(GenerationStageWork.Stage.CARVERS, 1));
            assertEquals(0, work.inFlightCount());
        } finally {
            release.countDown(); workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void occupiedNativeWorkersRunLowerStageDependenciesInline() throws Exception {
        var work = new GenerationStageWork();
        var occupied = new CountDownLatch(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = CompletableFuture.supplyAsync(() -> descend(work, 1, occupied), workers);
            var second = CompletableFuture.supplyAsync(() -> descend(work, 2, occupied), workers);
            assertEquals(11, first.get(5, TimeUnit.SECONDS));
            assertEquals(12, second.get(5, TimeUnit.SECONDS));
            assertEquals(0, work.inFlightCount());
        } finally {
            workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void sameOrHigherStageDependenciesFailBeforeWaitingAndFailuresCanRetry() {
        var work = new GenerationStageWork();
        assertThrows(IllegalStateException.class, () -> work.get(GenerationStageWork.Stage.FEATURES, 1,
                () -> work.get(GenerationStageWork.Stage.FEATURES, 2, () -> 1)));
        assertEquals(0, work.inFlightCount());
        assertThrows(IllegalStateException.class, () -> work.get(GenerationStageWork.Stage.BIOMES, 1,
                () -> work.get(GenerationStageWork.Stage.CARVERS, 1, () -> 1)));
        var failure = new IllegalArgumentException("fixture generation failure");
        assertSame(failure, assertThrows(IllegalArgumentException.class,
                () -> work.get(GenerationStageWork.Stage.STARTS, 1, () -> { throw failure; })));
        assertEquals(0, work.inFlightCount(), "failed work cannot poison a later retry");
        assertEquals(17, work.get(GenerationStageWork.Stage.STARTS, 1, () -> 17));
    }

    private static int descend(GenerationStageWork work, int column, CountDownLatch occupied) {
        Thread nativeWorker = Thread.currentThread();
        return work.get(GenerationStageWork.Stage.LIGHT, column, () -> {
            occupied.countDown(); await(occupied);
            return work.get(GenerationStageWork.Stage.MERGED, column, () ->
                    work.get(GenerationStageWork.Stage.FEATURES, column, () ->
                            work.get(GenerationStageWork.Stage.CARVERS, column, () ->
                                    work.get(GenerationStageWork.Stage.BIOMES, column, () ->
                                            work.get(GenerationStageWork.Stage.STARTS, column, () -> {
                                                assertSame(nativeWorker, Thread.currentThread()); return 10 + column;
                                            })))));
        });
    }

    private static void await(CountDownLatch latch) {
        try { if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Timed out awaiting test worker"); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
    }
}
