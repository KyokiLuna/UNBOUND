package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

class InspectionClipboardTest {
    @Test void delayedQueryCannotOverwriteANewerCopy() {
        var clipboard = new CoordinateClipboard();
        var first = clipboard.query();
        var second = clipboard.query();
        assertFalse(first.getAsBoolean());
        assertTrue(second.getAsBoolean());
        clipboard.publish(() -> "80", Runnable::run, Runnable::run, () -> true, text -> {}, () -> "80").join();
        assertFalse(second.getAsBoolean());
    }

    @Test void newerInspectionRetiresQueuedWriteAndOnlyFormatsTheLastWaitingSelection() {
        var clipboard = new CoordinateClipboard();
        var text = new AtomicReference<>("original");
        var client = new ArrayDeque<Runnable>();
        var worker = new ArrayDeque<Runnable>();
        var first = clipboard.query();
        var old = clipboard.publish(first, () -> "old", worker::add, client::add, () -> true, text::set, text::get);
        worker.remove().run();
        CompletableFuture<Integer> pending = null;
        for (int i = 0; i < 500; i++) {
            var ticket = clipboard.query();
            if (pending != null) assertTrue(pending.isCompletedExceptionally());
            int index = i;
            pending = clipboard.publish(ticket, () -> "new" + index, worker::add, client::add,
                    () -> true, text::set, text::get);
            assertTrue(worker.isEmpty());
        }
        assertTrue(clipboard.publish(first, () -> "late", worker::add, client::add,
                () -> true, text::set, text::get).isCompletedExceptionally());
        client.remove().run();
        assertTrue(old.isCompletedExceptionally());
        assertEquals("original", text.get());
        assertEquals(1, worker.size());
        worker.remove().run();
        client.remove().run();
        assertEquals(6, pending.join());
        assertEquals("new499", text.get());
    }

    @Test void manualCopySupersedesAnActiveInspectionAndItsWaitingReply() {
        var clipboard = new CoordinateClipboard();
        var text = new AtomicReference<>("original");
        var client = new ArrayDeque<Runnable>();
        var old = clipboard.publish(clipboard.query(), () -> "one", Runnable::run, client::add,
                () -> true, text::set, text::get);
        var next = clipboard.publish(clipboard.query(), () -> "two", Runnable::run, client::add,
                () -> true, text::set, text::get);
        var manual = clipboard.publish(() -> "manual", Runnable::run, client::add,
                () -> true, text::set, text::get);
        assertTrue(next.isCompletedExceptionally());
        client.remove().run();
        assertTrue(old.isCompletedExceptionally());
        assertEquals("original", text.get());
        client.remove().run();
        manual.join();
        assertEquals("manual", text.get());
    }

    @Test void targetInvalidationAndRejectedExecutorsReleaseTheFormatter() {
        var clipboard = new CoordinateClipboard();
        var client = new ArrayDeque<Runnable>();
        var text = new AtomicReference<>("original");
        var target = new AtomicBoolean(true);
        var stale = clipboard.publish(clipboard.query(), () -> "stale", Runnable::run, client::add,
                target::get, text::set, text::get);
        target.set(false);
        client.remove().run();
        assertTrue(stale.isCompletedExceptionally());
        var worker = new ArrayDeque<Runnable>();
        var failed = clipboard.publish(clipboard.query(), () -> "old", worker::add,
                task -> { throw new RejectedExecutionException(); }, () -> true, text::set, text::get);
        var waiting = clipboard.publish(clipboard.query(), () -> "new",
                task -> { throw new RejectedExecutionException(); }, client::add, () -> true, text::set, text::get);
        worker.remove().run();
        assertTrue(failed.isCompletedExceptionally());
        assertTrue(waiting.isCompletedExceptionally());
        assertEquals("original", text.get());
        clipboard.publish(clipboard.query(), () -> "retry", Runnable::run, Runnable::run, () -> true,
                text::set, text::get).join();
        assertEquals("retry", text.get());
    }

    @Test void inspectEntityRetainsExactFramePositionAndStripsOnlyNativeIdentityData() {
        var nbt = new NbtCompound();
        nbt.putString("UUID", "unique");
        nbt.putString("Dimension", "test:physical");
        nbt.putString("Pos", "old");
        nbt.putString("Label", "escaped \"quoted\" \\ path");
        String action = InspectionClipboard.entityAction("test:entity", nbt);
        assertTrue(action.contains("Label") && action.contains("quoted"));
        assertFalse(action.contains("UUID") || action.contains("Dimension") || action.contains("Pos"));
        assertEquals("unique", nbt.getString("UUID"));
        assertEquals("summon test:entity ~ ~ ~", InspectionClipboard.entityAction("test:entity", null));
        var origin = CoordinateText.parse(new SpaceId("test:terrain"), "10^(10^100)", "-1536", "TREE(3)-4");
        var point = origin.offset(new PhysicalPosition(-0.123456789, 82.0625, -1.03125));
        String copy = CoordinateText.inspect(point, action);
        assertEquals(point, CoordinateText.paste(copy, origin, 2));
        for (int i = 0; i < copy.length(); i++) {
            String partial = copy.substring(0, i);
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(partial, origin, 0));
        }
    }

    @Test void injectionTargetsTheNativeF3InspectionHandler() {
        assertTrue(java.util.Arrays.stream(net.minecraft.client.Keyboard.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().contains("unbound$inspectLogicalTarget")));
    }
}
