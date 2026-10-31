package dev.kyoki.unbound.network;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Serial disk/descriptor work; acknowledgments are issued only after its returned future completes. */
public final class HudPageReceiverWorker {
    private final HudPageTransport.Receiver receiver;
    private final Executor io;
    private CompletableFuture<?> tail = CompletableFuture.completedFuture(null);

    public HudPageReceiverWorker(HudPageTransport.Receiver receiver, Executor io) {
        this.receiver = receiver;
        this.io = io;
    }

    public synchronized CompletableFuture<Optional<LogicalHudPacket>> accept(HudPageTransport.Page page) {
        var result = tail.handle((value, failure) -> null).thenApplyAsync(ignored -> {
            try { return receiver.accept(page); }
            catch (IOException failure) { throw new UncheckedIOException(failure); }
        }, io);
        tail = result;
        return result;
    }

    public synchronized CompletableFuture<Void> reset() {
        var result = tail.handle((value, failure) -> null).thenRunAsync(() -> {
            try { receiver.reset(); }
            catch (IOException failure) { throw new UncheckedIOException(failure); }
        }, io);
        tail = result;
        return result;
    }
}
