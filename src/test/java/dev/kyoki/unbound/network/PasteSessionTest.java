package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PasteSessionTest {
    @TempDir Path directory;
    private final FrameState frame = FrameState.zero(new SpaceId("pack:valley"));
    private final GameplayPosition target = CoordinateText.parse(frame.space(), "-0.125", "81.5", "4." + "12".repeat(2200));
    private final Object connection = new Object();
    private final ArrayDeque<Runnable> server = new ArrayDeque<>();
    private final ArrayDeque<UUID> credits = new ArrayDeque<>();
    private final ArrayList<Optional<GameplayPosition>> results = new ArrayList<>();
    private long now;
    private boolean allowed = true;

    @Test void startMustContainTheTransferAndExactlyOneView() {
        var request = new CoordinateUpload.Start(UUID.randomUUID(), UUID.randomUUID());
        var wire = new PacketByteBuf(Unpooled.buffer());
        try {
            request.write(wire);
            assertEquals(32, wire.readableBytes());
            for (int length = 0; length < 32; length++) {
                int size = length;
                assertThrows(IllegalArgumentException.class, () -> CoordinateUpload.Start.read(new PacketByteBuf(wire.slice(0, size))));
            }
            assertEquals(request, CoordinateUpload.Start.read(wire));
            wire.readerIndex(0);
            wire.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> CoordinateUpload.Start.read(wire));
        } finally { wire.release(); }
    }

    private HudStreams.Session published(HudStreams<Object> streams, Object handler) throws Exception {
        var session = streams.open(handler, frame, null);
        session.last = new HudPageTransport.Local(session.transfer, 4, 80, 4);
        var page = session.ready.get(5, TimeUnit.SECONDS);
        session.sent(page);
        assertFalse(streams.current(handler, session.transfer, frame, null), "last credit required");
        streams.ack(handler, session.transfer, page.cursor());
        assertTrue(streams.current(handler, session.transfer, frame, null));
        return session;
    }

    private PasteSession session(HudStreams<Object> streams, UUID view, HudPageTransport.Sender sender) {
        return new PasteSession(new CoordinateUpload(sender.id(), directory, Runnable::run),
                () -> allowed && streams.current(connection, view, frame, null), () -> now, credits::add, results::add);
    }

    private void queueDestination(PasteSession paste, HudPageTransport.Sender sender) throws Exception {
        paste.start();
        int pages = 0;
        while (true) {
            var page = sender.next();
            paste.accept(new CoordinateUpload.Frame(credits.remove(), page), server::add);
            pages++;
            assertTrue(credits.isEmpty());
            assertEquals(1, server.size());
            if (page.next() == null) break;
            server.remove().run();
        }
        assertTrue(pages > 2);
        assertTrue(results.isEmpty());
    }

    @Test void identicalCorrectionAfterDecodeCancelsOnlyTheOldPasteAndAllowsRetry() throws Exception {
        try (var streams = new HudStreams<>();
             var first = new HudPageTransport.Sender(new LogicalHudPacket(target));
             var retry = new HudPageTransport.Sender(new LogicalHudPacket(target))) {
            var other = new Object();
            var peer = published(streams, other);
            var session = published(streams, connection);
            UUID old = session.transfer;
            assertFalse(streams.current(other, old, frame, null));
            assertFalse(streams.current(connection, old, FrameState.zero(frame.space()), null));
            assertFalse(streams.current(connection, old, frame, target));
            try (var paste = session(streams, old, first)) {
                queueDestination(paste, first);
                var change = streams.beforePlacement(connection,
                        new PlayerPositionLookS2CPacket(4, 80, 4, 0, 0, Set.of(), 7), true);
                assertNotNull(change.resume());
                assertFalse(streams.current(connection, change.resume(), frame, null), "needs the fresh pose");
                assertSame(session, streams.open(connection, frame, null));
                session.last = new HudPageTransport.Local(change.resume(), 4, 80, 4);
                server.remove().run();
                assertEquals(List.of(Optional.empty()), results);
                assertTrue(credits.isEmpty());
                assertTrue(streams.current(other, peer.transfer, frame, null));
                results.clear();
            }
            try (var late = session(streams, old, retry)) {
                late.start();
                assertTrue(credits.isEmpty(), "a delayed START cannot join the replacement view");
                assertEquals(Optional.empty(), results.remove(0));
            }
            try (var paste = session(streams, session.transfer, retry)) {
                queueDestination(paste, retry);
                session.last = new HudPageTransport.Local(session.transfer, 4.25, 80, 4);
                server.remove().run();
                assertEquals(List.of(Optional.of(target)), results);
            }
        }
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void replayOrIdleTimeoutCannotGrantAnotherPageAfterWorkerCompletion() throws Exception {
        try (var streams = new HudStreams<>()) {
            var live = published(streams, connection);
            for (boolean replay : new boolean[]{true, false}) {
                try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(target));
                     var paste = session(streams, live.transfer, sender)) {
                    paste.start();
                    var first = new CoordinateUpload.Frame(credits.remove(), sender.next());
                    assertNotNull(first.page().next());
                    paste.accept(first, server::add);
                    assertTrue(credits.isEmpty());
                    if (replay) {
                        paste.accept(first, server::add);
                    } else {
                        now += CoordinatePasteNetworking.TIMEOUT - 1;
                        assertTrue(paste.check());
                        now++;
                        assertFalse(paste.check());
                    }
                    assertEquals(List.of(Optional.empty()), results);
                    server.remove().run();
                    assertFalse(paste.check());
                    assertEquals(List.of(Optional.empty()), results);
                    assertTrue(credits.isEmpty());
                    assertTrue(server.isEmpty());
                    results.clear();
                }
            }
        }
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void closedSessionCannotPublishIntoAReplacementUsingTheSameTransferId() throws Exception {
        var work = new ArrayDeque<Runnable>();
        try (var streams = new HudStreams<>();
             var sender = new HudPageTransport.Sender(new LogicalHudPacket(target))) {
            var live = published(streams, connection);
            var page = sender.next();
            var original = new PasteSession(new CoordinateUpload(sender.id(), directory, work::add),
                    () -> true, () -> now, credits::add, results::add);
            original.start();
            UUID old = credits.remove();
            original.accept(new CoordinateUpload.Frame(old, page), server::add);
            original.close();
            try (var replacement = session(streams, live.transfer, sender)) {
                replacement.start();
                UUID fresh = credits.remove();
                assertNotEquals(old, fresh);
                work.remove().run();
                server.remove().run();
                assertTrue(results.isEmpty());
                assertTrue(credits.isEmpty());
                replacement.accept(new CoordinateUpload.Frame(fresh, page), server::add);
                server.remove().run();
                assertEquals(1, credits.size());
                assertTrue(results.isEmpty());
            }
        }
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void timeoutRevocationDisconnectOrCancellationBetweenDecodeAndDeliveryCannotTravel() throws Exception {
        try (var streams = new HudStreams<>()) {
            for (String event : new String[]{"timeout", "revoke", "disconnect", "cancel"}) {
                var session = published(streams, connection);
                try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(target));
                     var paste = session(streams, session.transfer, sender)) {
                    queueDestination(paste, sender);
                    switch (event) {
                        case "timeout" -> now += CoordinatePasteNetworking.TIMEOUT;
                        case "revoke" -> allowed = false;
                        case "disconnect" -> streams.disconnect(connection);
                        case "cancel" -> paste.close();
                    }
                    server.remove().run();
                    if (event.equals("cancel")) assertTrue(results.isEmpty());
                    else assertEquals(List.of(Optional.empty()), results, event);
                    assertTrue(credits.isEmpty());
                    allowed = true;
                    results.clear();
                    streams.disconnect(connection);
                }
            }
        }
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }
}
