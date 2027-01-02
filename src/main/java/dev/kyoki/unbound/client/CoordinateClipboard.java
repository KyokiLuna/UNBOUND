package dev.kyoki.unbound.client;

import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One formatter across inspector screens and keyboard shortcuts, with one replaceable waiting request. */
final class CoordinateClipboard {
    static final int XYZ = -1;
    static final CoordinateClipboard SHARED = new CoordinateClipboard();
    private volatile Object pendingQuery;
    private Request active, waiting;

    private record Request(BooleanSupplier ticket, Supplier<String> format, Executor worker, Executor client,
            BooleanSupplier current, Consumer<String> write, Supplier<String> read, CompletableFuture<Integer> result)
            implements Supplier<String> {
        boolean superseded() { return ticket != null && !ticket.getAsBoolean(); }
        boolean retired() { return result.isCancelled() || superseded(); }
        // Only the future and the volatile query ticket are worker-safe. Keep the client
        // handoff even when skipping a large format so queued copies advance in order.
        @Override public String get() { return retired() ? null : format.get(); }
        // Only checked on client-thread admission. Direct owners test screen and HUD identity.
        boolean liveDirect() { return ticket == null && !result.isCancelled() && current.getAsBoolean(); }
    }

    /** Selection and native writes run on the client thread. A failed worker may release the slot itself. */
    BooleanSupplier query() {
        Object ticket = new Object();
        Request obsolete = null;
        synchronized (this) {
            pendingQuery = ticket;
            if (waiting != null && waiting.superseded()) {
                obsolete = waiting;
                waiting = null;
            }
        }
        if (obsolete != null) obsolete.result.cancel(false);
        return () -> ticket == pendingQuery;
    }

    CompletableFuture<Integer> copy(GameplayPosition point, int axis, Executor worker, Executor client,
            BooleanSupplier current, Consumer<String> write, Supplier<String> read) {
        return publish(() -> axis == XYZ ? CoordinateText.command(point) : CoordinateText.quotedAxis(point, axis),
                worker, client, current, write, read);
    }

    CompletableFuture<Integer> publish(Supplier<String> format, Executor worker, Executor client,
            BooleanSupplier current, Consumer<String> write, Supplier<String> read) {
        return publish(null, format, worker, client, current, write, read);
    }

    CompletableFuture<Integer> publish(BooleanSupplier ticket, Supplier<String> format,
            Executor worker, Executor client, BooleanSupplier current, Consumer<String> write, Supplier<String> read) {
        var request = new Request(ticket, format, worker, client, current, write, read, new CompletableFuture<>());
        boolean startNow;
        Request obsolete;
        synchronized (this) {
            if (request.superseded())
                return CompletableFuture.failedFuture(new IllegalStateException("Inspection superseded"));
            // A retired view may still be formatting. Keep that worker serial, but admit its successor.
            if ((ticket == null && active != null && active.liveDirect())
                    || (waiting != null && waiting.liveDirect()))
                return CompletableFuture.failedFuture(new IllegalStateException("Coordinate copy already running"));
            if (ticket == null) pendingQuery = null;
            obsolete = waiting;
            startNow = active == null;
            if (startNow) active = request;
            else waiting = request;
        }
        if (obsolete != null) obsolete.result.cancel(false);
        if (startNow) start(request);
        return request.result;
    }

    private void start(Request request) {
        try {
            CompletableFuture.supplyAsync(request, request.worker)
                    .thenApplyAsync(text -> {
                        if (text == null || request.retired() || !request.current.getAsBoolean())
                            throw new IllegalStateException("Coordinate view closed");
                        request.write.accept(text);
                        if (!text.equals(request.read.get())) throw new IllegalStateException("Clipboard verification failed");
                        return text.length();
                    }, request.client).whenComplete((length, failure) -> finish(request, length, failure));
        } catch (RuntimeException failure) {
            finish(request, null, failure);
        }
    }

    private void finish(Request request, Integer length, Throwable failure) {
        Request next;
        synchronized (this) {
            next = waiting;
            if (next != null && next.result.isCancelled()) next = null;
            active = next;
            waiting = null;
        }
        if (next != null) start(next);
        if (failure == null) request.result.complete(length);
        else request.result.completeExceptionally(failure);
    }
}
