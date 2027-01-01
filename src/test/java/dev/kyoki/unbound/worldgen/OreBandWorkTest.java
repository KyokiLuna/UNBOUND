package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class OreBandWorkTest {
    @Test void partialRejectionStillDrainsEveryOwnerExactlyOnce() throws Exception {
        var context = new WorldgenSampling(34).logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var submissions = new AtomicInteger();
        var workers = new ForkJoinPool(2) {
            @Override public void execute(Runnable task) {
                if (submissions.incrementAndGet() == 2) throw new RejectedExecutionException("closing");
                super.execute(task);
            }
        };
        var counts = new AtomicIntegerArray(9);
        try {
            workers.submit(() -> {
                var before = GenerationContext.current();
                var builds = new java.util.ArrayList<Runnable>();
                for (int i = 0; i < counts.length(); i++) {
                    int owner = i;
                    builds.add(() -> {
                        assertSame(context, GenerationContext.current());
                        counts.incrementAndGet(owner);
                    });
                }
                OreBandWork.run(context, workers, builds);
                assertSame(before, GenerationContext.current());
                assertEquals(2, submissions.get());
                for (int i = 0; i < counts.length(); i++) assertEquals(1, counts.get(i), "owner " + i);
            }).get(15, TimeUnit.SECONDS);
        } finally { workers.shutdownNow(); }
    }

    @Test void cancelledOwnerRestoresFrameAndWaitsForStolenWork() throws Exception {
        var context = new WorldgenSampling(35).logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var workers = new ForkJoinPool(2);
        var started = new CountDownLatch(1);
        var cancelled = new CountDownLatch(1);
        var drained = new AtomicBoolean();
        var reason = new CancellationException("discarded owner");
        try {
            workers.submit(() -> {
                var before = GenerationContext.current();
                var caught = assertThrows(CancellationException.class, () -> OreBandWork.run(context, workers, List.of(
                        () -> {
                            await(started);
                            throw reason;
                        }, cancelled::countDown, () -> {
                            assertSame(context, GenerationContext.current());
                            started.countDown();
                            await(cancelled);
                            drained.set(true);
                        })));
                assertSame(reason, caught);
                assertTrue(drained.get());
                assertSame(before, GenerationContext.current());
            }).get(15, TimeUnit.SECONDS);
        } finally { workers.shutdownNow(); }
    }

    @Test void capturedWorkersFinishBeforeFailureEscapes() throws Exception {
        var context = new WorldgenSampling(31).logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var workers = new ForkJoinPool(2);
        var started = new CountDownLatch(1);
        var failed = new CountDownLatch(1);
        var drained = new AtomicBoolean();
        var other = new AtomicReference<Thread>();
        var failure = new IllegalStateException("failed owner");
        try {
            workers.submit(() -> {
                var caller = Thread.currentThread();
                var previous = GenerationContext.current();
                var caught = assertThrows(IllegalStateException.class, () -> OreBandWork.run(context, workers, List.of(
                        () -> {
                            assertSame(context, GenerationContext.current());
                            await(started);
                            failed.countDown();
                            throw failure;
                        }, () -> {
                            other.set(Thread.currentThread());
                            assertSame(context, GenerationContext.current());
                            started.countDown();
                            await(failed);
                            drained.set(true);
                        })));
                assertSame(failure, caught);
                assertTrue(drained.get());
                assertNotSame(caller, other.get());
                assertSame(previous, GenerationContext.current());
            }).get(15, TimeUnit.SECONDS);
        } finally { workers.shutdownNow(); }
    }

    private static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(5, TimeUnit.SECONDS)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); fail(e); }
    }

    @Test void waitingForStolenWorkCannotRunUnrelatedGenerationUnderTheRecipientFrame() throws Exception {
        var context = new WorldgenSampling(33).logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var workers = new ForkJoinPool(2, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, true);
        var queued = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var contaminated = new AtomicBoolean();
        try {
            workers.submit(() -> context.run(() -> FeatureBarrier.nativeTask(() -> {
                OreBandWork.run(context, workers, List.of(() -> await(queued), () -> {
                    // Another native task can be queued on the thief while this build is active.
                    workers.execute(() -> {
                        contaminated.set(GenerationContext.current() != null ||
                                !FeatureBarrier.intercept(net.minecraft.world.chunk.ChunkStatus.INITIALIZE_LIGHT));
                        finished.countDown();
                    });
                    queued.countDown();
                    try { finished.await(500, TimeUnit.MILLISECONDS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); fail(e); }
                }));
                return null;
            }))).get(15, TimeUnit.SECONDS);
            await(finished);
            assertFalse(contaminated.get(), "unrelated task inherited recipient generation state");
        } finally { workers.shutdownNow(); }
    }

    @Test void nonWorkerAndSingleWorkerKeepTheCallingThread() throws Exception {
        var context = new WorldgenSampling(32).logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var workers = new ForkJoinPool(1);
        Runnable check = () -> {
            Thread caller = Thread.currentThread();
            var before = GenerationContext.current();
            var seen = new java.util.ArrayList<Integer>();
            OreBandWork.run(context, workers, List.of(() -> {
                assertSame(caller, Thread.currentThread());
                assertSame(context, GenerationContext.current());
                seen.add(1);
            }, () -> {
                assertSame(caller, Thread.currentThread());
                seen.add(2);
            }));
            assertEquals(List.of(1, 2), seen);
            assertSame(before, GenerationContext.current());
        };
        try {
            check.run();
            workers.submit(check).get(15, TimeUnit.SECONDS);
        } finally { workers.shutdownNow(); }
    }
}
