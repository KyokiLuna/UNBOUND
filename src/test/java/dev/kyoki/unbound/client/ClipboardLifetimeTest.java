package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ClipboardLifetimeTest {
    private final CoordinateClipboard clipboard = new CoordinateClipboard();
    private final ArrayDeque<Runnable> worker = new ArrayDeque<>(), client = new ArrayDeque<>();
    private final ArrayDeque<String> writes = new ArrayDeque<>();
    private final GameplayPosition point =
            CoordinateText.parse(new SpaceId("test:world"), "-0.125", "10^(10^100)+2", "13/3");

    @Test void cancelledAndSupersededCopiesSkipQueuedFormatting() {
        for (boolean inspection : new boolean[]{false, true}) {
            var formatted = new AtomicBoolean();
            var queried = new AtomicBoolean();
            var ticket = inspection ? clipboard.query() : null;
            var old = clipboard.publish(ticket, () -> {
                formatted.set(true);
                return CoordinateText.command(point);
            }, worker::add, client::add, () -> { queried.set(true); return true; }, writes::add, writes::getLast);
            if (!inspection) assertTrue(old.cancel(false));
            // A manual copy also retires an inspection that has not started formatting yet.
            var fresh = clipboard.copy(point, 2, worker::add, client::add, () -> true, writes::add, writes::getLast);
            assertEquals(1, worker.size());
            worker.remove().run();
            assertFalse(formatted.get());
            client.remove().run();
            assertTrue(old.isCompletedExceptionally());
            assertFalse(queried.get());
            assertTrue(writes.isEmpty());
            worker.remove().run();
            client.remove().run();
            assertEquals(CoordinateText.quotedAxis(point, 2), writes.remove());
            assertTrue(fresh.join() > 0);
            assertTrue(writes.isEmpty() && worker.isEmpty() && client.isEmpty());
        }
    }

    @Test void queuedWorkerDoesNotReadClientStateAndRechecksAfterFormatting() {
        var live = new AtomicBoolean(true);
        var checks = new ArrayDeque<Boolean>();
        var old = clipboard.publish(clipboard.query(), () -> {
            live.set(false);
            return CoordinateText.command(point);
        }, worker::add, client::add, () -> {
            checks.add(live.get());
            return live.get();
        }, writes::add, writes::getLast);
        worker.remove().run();
        assertTrue(checks.isEmpty());
        client.remove().run();
        assertFalse(checks.remove());
        assertTrue(checks.isEmpty() && old.isCompletedExceptionally() && writes.isEmpty());
    }

    @Test void removalCancelsAFormattedCopyEvenIfTheInspectorReopensBeforePublication() {
        var old = clipboard.copy(point, 0, worker::add, client::add, () -> true, writes::add, writes::getLast);
        worker.remove().run();
        assertTrue(old.cancel(false));
        client.remove().run();
        assertTrue(writes.isEmpty());
    }

    @Test void reconnectReplacesAWaitingDirectCopyBeforeTheOldInspectionFinishes() {
        var old = clipboard.publish(clipboard.query(), () -> "old", worker::add, client::add,
                () -> true, writes::add, writes::getLast);
        var connected = new AtomicBoolean(true);
        var queued = clipboard.copy(point, 0, worker::add, client::add, connected::get, writes::add, writes::getLast);
        connected.set(false);
        var retry = clipboard.copy(point, CoordinateClipboard.XYZ, worker::add, client::add,
                () -> true, writes::add, writes::getLast);
        assertFalse(retry.isDone());
        assertTrue(queued.isCompletedExceptionally());
        assertEquals(1, worker.size());
        worker.remove().run();
        client.remove().run();
        assertTrue(old.isCompletedExceptionally());
        assertTrue(writes.isEmpty());
        worker.remove().run();
        client.remove().run();
        retry.join();
        assertEquals(1, writes.size());
        assertEquals(point, CoordinateText.paste(writes.getFirst(), point, 2));
    }

    @Test void cancelledWaitingCopyYieldsToTheNextInspectionButLiveDirectCopyIsProtected() {
        var old = clipboard.publish(clipboard.query(), () -> "old", worker::add, client::add,
                () -> true, writes::add, writes::getLast);
        var queued = clipboard.copy(point, 1, worker::add, client::add, () -> true, writes::add, writes::getLast);
        assertTrue(clipboard.publish(clipboard.query(), () -> "blocked", worker::add, client::add,
                () -> true, writes::add, writes::getLast).isCompletedExceptionally());
        assertTrue(queued.cancel(false));
        var next = clipboard.publish(clipboard.query(), () -> "next", worker::add, client::add,
                () -> true, writes::add, writes::getLast);
        assertFalse(next.isDone());
        worker.remove().run();
        client.remove().run();
        assertTrue(old.isCompletedExceptionally());
        worker.remove().run();
        client.remove().run();
        assertEquals(4, next.join());
        assertEquals(1, writes.size());
        assertEquals("next", writes.getFirst());
    }
}
