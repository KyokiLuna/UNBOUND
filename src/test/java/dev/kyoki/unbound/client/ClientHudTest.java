package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.network.CoordinateUpload;
import dev.kyoki.unbound.network.HudPageReceiverWorker;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientHudTest {
    @TempDir Path directory;

    @Test void newFrameCancelsAnUnfinishedLiteralAndDropsItsStaleCredit() throws Exception {
        var jobs = new ArrayDeque<Runnable>();
        var client = new ArrayDeque<Runnable>();
        var worker = new HudPageReceiverWorker(new HudPageTransport.Receiver(new PagedValueStore(directory)), jobs::add);
        var hud = new ClientHud<Object>(worker, client::add);
        var handler = new Object();
        var space = new SpaceId("unbound:overworld");
        var point = CoordinateText.parse(space, "-0." + "12".repeat(2200), "80", "10^(10^100)");
        var credits = new ArrayDeque<UUID>();
        try (var first = new HudPageTransport.Sender(new LogicalHudPacket(point))) {
            var page = first.next();
            assertNotNull(page.next());
            hud.local(handler, new HudPageTransport.Local(first.id(), 1, 2, 3));
            hud.page(handler, page, () -> handler, () -> credits.add(first.id()));
            hud.local(handler, new HudPageTransport.Local(UUID.randomUUID(), 1, 2, 3));
            while (!jobs.isEmpty()) jobs.remove().run();
            while (!client.isEmpty()) client.remove().run();
            assertTrue(credits.isEmpty());
            assertNull(hud.position());
            try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
        }
    }

    @Test void exactSelectedPositionSurvivesPagedHudClipboardAndUploadButExpiresOnDisconnect() throws Exception {
        var jobs = new ArrayDeque<Runnable>();
        var client = new ArrayDeque<Runnable>();
        var worker = new HudPageReceiverWorker(new HudPageTransport.Receiver(new PagedValueStore(directory)), jobs::add);
        var hud = new ClientHud<Object>(worker, client::add);
        var connection = new Object();
        var space = new SpaceId("unbound:overworld");
        var origin = CoordinateText.parse(space, "10^(10^100)", "-0." + "12".repeat(2200), "TREE(3)-2");
        var physical = new PhysicalPosition(-0.125, 81.5, 4.0625);
        var credits = new ArrayDeque<UUID>();
        try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(origin))) {
            hud.local(connection, new HudPageTransport.Local(sender.id(), physical.x(), physical.y(), physical.z()));
            for (int count = 1; ; count++) {
                var page = sender.next();
                hud.page(connection, page, () -> connection, () -> credits.add(page.cursor()));
                jobs.remove().run();
                assertTrue(credits.isEmpty());
                client.remove().run();
                assertEquals(page.cursor(), credits.remove());
                if (page.next() == null) {
                    assertTrue(count > 2);
                    break;
                }
                assertNull(hud.position());
            }
        }
        var selected = hud.position().position();
        var atCopy = hud.origin(connection, space.value());
        assertEquals(origin.offset(physical), selected);
        var text = new AtomicReference<>("unmodified");
        var clipboard = new CoordinateClipboard();
        var copy = clipboard.copy(selected, CoordinateClipboard.XYZ, jobs::add, client::add,
                () -> hud.origin(connection, space.value()) == atCopy, text::set, text::get);
        jobs.remove().run();
        client.remove().run();
        assertTrue(copy.join() > 65536);
        var parsed = CoordinateText.paste(text.get(), origin, 0);
        assertEquals(selected, parsed);
        try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(parsed));
             var upload = new CoordinateUpload(sender.id(), directory, Runnable::run)) {
            for (;;) {
                var page = sender.next();
                var received = upload.accept(new CoordinateUpload.Frame(upload.credit(), page)).join();
                if (page.next() == null) {
                    assertEquals(selected, received.orElseThrow());
                    break;
                }
                assertTrue(received.isEmpty());
            }
        }
        var stale = clipboard.copy(selected, 1, jobs::add, client::add,
                () -> hud.origin(connection, space.value()) == atCopy, text::set, text::get);
        jobs.remove().run();
        assertTrue(hud.disconnect(connection));
        client.remove().run();
        assertTrue(stale.isCompletedExceptionally());
        assertEquals(CoordinateText.command(selected), text.get());
        while (!jobs.isEmpty()) jobs.remove().run();
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void stalePagesAndDisconnectCannotReplaceAReconnectedPosition() throws Exception {
        var jobs = new ArrayDeque<Runnable>();
        var client = new ArrayDeque<Runnable>();
        var worker = new HudPageReceiverWorker(new HudPageTransport.Receiver(new PagedValueStore(directory)), jobs::add);
        var hud = new ClientHud<Object>(worker, client::add);
        var before = new Object();
        var after = new Object();
        var space = new SpaceId("unbound:overworld");
        var point = CoordinateText.parse(space, "-0.125", "80.5", "4");
        var credits = new ArrayDeque<UUID>();
        try (var first = new HudPageTransport.Sender(new LogicalHudPacket(point));
             var second = new HudPageTransport.Sender(new LogicalHudPacket(point))) {
            hud.local(before, new HudPageTransport.Local(first.id(), 1, 2, 3));
            var stale = first.next();
            hud.page(before, stale, () -> before, () -> credits.add(first.id()));
            jobs.remove().run();
            hud.local(after, new HudPageTransport.Local(second.id(), 4, 5, 6));
            hud.disconnect(before);
            hud.page(before, stale, () -> after, () -> credits.add(first.id()));
            client.remove().run();
            assertTrue(credits.isEmpty());
            assertNull(hud.position());
            while (!jobs.isEmpty()) jobs.remove().run();
            while (true) {
                var page = second.next();
                hud.page(after, page, () -> after, () -> credits.add(second.id()));
                if (page.next() == null) hud.local(after, new HudPageTransport.Local(second.id(), 7, 8, 9));
                jobs.remove().run();
                client.remove().run();
                assertEquals(second.id(), credits.remove());
                if (page.next() == null) break;
            }
            assertEquals(point.offset(new PhysicalPosition(7, 8, 9)), hud.position().position());
            assertNull(hud.origin(before, space.value()));
            assertEquals(point, hud.origin(after, space.value()).position());
            assertNull(hud.origin(after, "unbound:the_end"));
            hud.local(after, new HudPageTransport.Local(UUID.randomUUID(), 7, 8, 9));
            assertNull(hud.origin(after, space.value()));
            assertNull(hud.position());
            hud.disconnect(after);
            while (!jobs.isEmpty()) jobs.remove().run();
            try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
        }
    }
}
