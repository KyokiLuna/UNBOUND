package dev.kyoki.unbound.frame;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Server-thread state for one parked job. Let already submitted chunk saves drain
 * between ticks. The final synchronous save still owns durability and the commit.
 */
final class OldFrameWrites {
    private CompletableFuture<Void> pending;
    private boolean stale;

    boolean ready(boolean idle, Supplier<CompletableFuture<Void>> drain) {
        if (pending != null) {
            if (!idle) stale = true;
            if (!pending.isDone()) return false;
            pending.join(); // propagate storage errors to the existing journal recovery
            pending = null;
            if (!stale) return true;
        }
        if (!idle) return false;
        stale = false;
        pending = drain.get();
        return false;
    }
}
