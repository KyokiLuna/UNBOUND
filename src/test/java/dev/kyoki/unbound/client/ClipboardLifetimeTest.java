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
