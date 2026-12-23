package dev.kyoki.unbound.network;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;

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

    /** A paste belongs to the fully acknowledged view, even across same-pose corrections. */
    boolean current(H connection, UUID view, FrameState frame, GameplayPosition boundOrigin) {
        var session = sessions.get(connection);
        return session != null && session.frame == frame && session.boundOrigin == boundOrigin
                && session.transfer.equals(view) && session.complete && !session.failed && session.awaiting == null
                && session.last != null && session.last.origin().equals(view);
    }

    void ack(H connection, UUID origin, UUID cursor) {
        var session = sessions.get(connection);
        if (session == null || !origin.equals(session.transfer) || !cursor.equals(session.awaiting)) return;
        session.awaiting = null;
        if (!session.complete && !session.failed) session.next();
    }

    static boolean placesPlayer(Packet<?> packet) {
        return packet instanceof PlayerPositionLookS2CPacket || packet instanceof PlayerRespawnS2CPacket;
    }

    /** Respawn can reuse the same connection, frame and pose. New pages must have a new transfer ID. */
    HudPageTransport.Placement beforePlacement(H connection, Packet<?> packet, boolean negotiated) {
        if (!placesPlayer(packet)) return null;
        var session = sessions.get(connection);
        if (session == null) return null;
        if (negotiated && packet instanceof PlayerPositionLookS2CPacket && session.complete
                && !session.failed && session.awaiting == null) {
            // The last page was acknowledged. Do not stream a potentially huge descriptor on every
            // correction. open() must still match both the frame and binding at the next world tick.
            if (session.last == null) return null;
            var previous = session.transfer;
            session.transfer = UUID.randomUUID();
            session.last = null;
            return new HudPageTransport.Placement(previous, session.transfer);
        }
        return new HudPageTransport.Placement(disconnect(connection), null);
    }

    UUID disconnect(H connection) {
        var session = sessions.remove(connection);
        if (session == null) return null;
        session.close();
        return session.transfer;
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
        UUID transfer;
        HudPageTransport.Local last;
        private UUID awaiting;
        private boolean complete;
        boolean failed;

        private Session(FrameState frame, GameplayPosition boundOrigin) throws IOException {
            this.frame = frame;
            this.boundOrigin = boundOrigin;
            var origin = boundOrigin == null ? frame.capture(0, 0, 0) : boundOrigin;
            sender = new HudPageTransport.Sender(new LogicalHudPacket(origin));
            transfer = sender.id();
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
