package dev.kyoki.unbound.network;

import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Server-thread lifetime of one confirmed paste. Only page decoding runs on a worker. */
final class PasteSession implements AutoCloseable {
    private final CoordinateUpload upload;
    private final BooleanSupplier authorized;
    private final LongSupplier clock;
    private final Consumer<UUID> grant;
    private final Consumer<Optional<GameplayPosition>> finish;
    private long last;
    private boolean closed;

    PasteSession(CoordinateUpload upload, BooleanSupplier authorized, LongSupplier clock,
            Consumer<UUID> grant, Consumer<Optional<GameplayPosition>> finish) {
        this.upload = upload;
        this.authorized = authorized;
        this.clock = clock;
        this.grant = grant;
        this.finish = finish;
        last = clock.getAsLong();
    }

    UUID id() { return upload.transfer(); }

    void start() {
        if (check()) grant.accept(upload.credit());
    }

    boolean check() {
        if (closed) return false;
        if (clock.getAsLong() - last < CoordinatePasteNetworking.TIMEOUT && authorized.getAsBoolean()) return true;
        end(Optional.empty());
        return false;
    }

    void accept(CoordinateUpload.Frame frame, Executor server) {
        if (!id().equals(frame.page().transfer()) || !check()) return;
        try {
            var decoded = upload.accept(frame);
            last = clock.getAsLong();
            decoded.whenCompleteAsync((point, failure) -> {
                // A replacement, disconnect or explicit cancel closes this object before late callbacks run.
                if (!check()) return;
                if (failure != null) end(Optional.empty());
                else if (point.isPresent()) end(point);
                else grant.accept(upload.credit());
            }, server);
        } catch (RuntimeException invalid) {
            end(Optional.empty());
        }
    }

    private void end(Optional<GameplayPosition> target) {
        if (closed) return;
        try { close(); }
        finally { finish.accept(target); }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        upload.close();
    }
}
