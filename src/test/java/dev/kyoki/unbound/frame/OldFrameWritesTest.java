package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class OldFrameWritesTest {
    @Test void waitsAcrossTicksWithoutBlockingOrResubmitting() {
        var writes = new OldFrameWrites();
        var calls = new AtomicInteger();
        var pending = new CompletableFuture<Void>() {
            @Override public Void join() {
                assertTrue(isDone(), "server must not block on queued writes");
                return super.join();
            }
        };
        Supplier<CompletableFuture<Void>> submit = () -> { calls.incrementAndGet(); return pending; };
        assertFalse(writes.ready(false, submit));
        assertEquals(0, calls.get());
        for (int i = 0; i < 100; i++) assertFalse(writes.ready(true, submit));
        pending.complete(null);
        assertTrue(writes.ready(true, submit));
        assertEquals(1, calls.get());
    }

    @Test void newlyLoadedChunksRequireAnotherFence() {
        var writes = new OldFrameWrites();
        var first = new CompletableFuture<Void>();
        var second = new CompletableFuture<Void>();
        assertFalse(writes.ready(true, () -> first));
        assertFalse(writes.ready(false, () -> fail("still active")));
        first.complete(null);
        assertFalse(writes.ready(true, () -> second));
        second.complete(null);
        assertTrue(writes.ready(true, () -> fail("already drained")));
    }

    @Test void failedWritesReachRecoveryEvenWhenMoreChunksArrive() {
        var writes = new OldFrameWrites();
        var pending = new CompletableFuture<Void>();
        assertFalse(writes.ready(true, () -> pending));
        var error = new IOException("old frame write failed");
        pending.completeExceptionally(error);
        var thrown = assertThrows(CompletionException.class, () -> writes.ready(false, () -> fail()));
        assertSame(error, thrown.getCause());
    }
}
