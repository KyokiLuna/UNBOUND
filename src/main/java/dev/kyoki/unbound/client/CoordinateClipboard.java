package dev.kyoki.unbound.client;

import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One in-flight copy across inspector screens and the keyboard shortcut. */
final class CoordinateClipboard {
    static final int XYZ = -1;
    static final CoordinateClipboard SHARED = new CoordinateClipboard();
    private final AtomicBoolean busy = new AtomicBoolean();

    CompletableFuture<Integer> copy(GameplayPosition point, int axis, Executor worker, Executor client,
            BooleanSupplier current, Consumer<String> write, Supplier<String> read) {
        if (!busy.compareAndSet(false, true))
            return CompletableFuture.failedFuture(new IllegalStateException("Coordinate copy already running"));
        try {
            var copy = CompletableFuture.supplyAsync(() -> axis == XYZ
                    ? CoordinateText.command(point) : CoordinateText.axis(point, axis), worker)
                    .thenApplyAsync(text -> {
                        if (!current.getAsBoolean()) throw new IllegalStateException("Coordinate view closed");
                        write.accept(text);
                        if (!text.equals(read.get())) throw new IllegalStateException("Clipboard verification failed");
                        return text.length();
                    }, client);
            return copy.whenComplete((ignored, failure) -> busy.set(false));
        } catch (RuntimeException failure) {
            busy.set(false);
            return CompletableFuture.failedFuture(failure);
        }
    }
}
