package dev.kyoki.unbound.network;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Owned on the server thread. A reconnect needs a new stream even at the same native pose. */
final class HudStreams<H> implements AutoCloseable {
    private final Map<H, Session> sessions = new IdentityHashMap<>();

    Session open(H connection, FrameState frame, GameplayPosition boundOrigin) throws IOException {
        var session = sessions.get(connection);
        if (session != null && session.frame == frame && session.boundOrigin == boundOrigin) return session;
        disconnect(connection);
        session = new Session(frame, boundOrigin);
        sessions.put(connection, session);
        return session;
    }

    void ack(H connection, UUID origin, UUID cursor) {
        var session = sessions.get(connection);
        if (session == null || !origin.equals(session.sender.id()) || !cursor.equals(session.awaiting)) return;
        session.awaiting = null;
        if (!session.complete && !session.failed) session.next();
    }

    void disconnect(H connection) {
        var session = sessions.remove(connection);
        if (session != null) session.close();
    }

    @Override public void close() {
        sessions.values().forEach(Session::close);
        sessions.clear();
    }

    static final class Session {
        private final FrameState frame;
        private final GameplayPosition boundOrigin;
        final HudPageTransport.Sender sender;
        CompletableFuture<HudPageTransport.Page> ready;
        HudPageTransport.Local last;
        private UUID awaiting;
        private boolean complete;
        boolean failed;

        private Session(FrameState frame, GameplayPosition boundOrigin) throws IOException {
            this.frame = frame;
            this.boundOrigin = boundOrigin;
            var origin = boundOrigin == null ? frame.capture(0, 0, 0) : boundOrigin;
            sender = new HudPageTransport.Sender(new LogicalHudPacket(origin));
            try { next(); }
            catch (RuntimeException problem) { close(); throw problem; }
        }

        private void next() {
            ready = CompletableFuture.supplyAsync(() -> {
                try { return sender.next(); }
                catch (IOException failure) { throw new UncheckedIOException(failure); }
            });
        }

        void sent(HudPageTransport.Page page) {
            awaiting = page.cursor();
            ready = null;
            complete = page.next() == null;
            if (complete) close();
        }

        void close() {
            try { sender.close(); }
            catch (IOException failure) { dev.kyoki.unbound.Unbound.LOGGER.warn("HUD stream cleanup failed", failure); }
            if (ready != null) ready.cancel(true);
        }
    }
}
