package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.ArrayDeque;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CoordinateClipboardTest {
    private final CoordinateClipboard clipboard = new CoordinateClipboard();
    private final AtomicReference<String> text = new AtomicReference<>("original");
    private final GameplayPosition point =
            CoordinateText.parse(new SpaceId("test:world"), "-0.125", "80.5", "13/3");

    @Test void keyboardMixinAppliesToThePinnedClient() {
        assertTrue(java.util.Arrays.stream(net.minecraft.client.Keyboard.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().contains("unbound$copyLogicalPosition")));
    }

    @Test void selectionIsCapturedAndPublishingWaitsForClient() {
        var worker = new ArrayDeque<Runnable>();
        var client = new ArrayDeque<Runnable>();
        int axis = 0;
        var copy = clipboard.copy(point, axis, worker::add, client::add, () -> true, text::set, text::get);
        axis = 1;
        assertTrue(clipboard.copy(point, axis, worker::add, client::add, () -> true, text::set, text::get)
                .isCompletedExceptionally());
        worker.remove().run();
        assertEquals("original", text.get());
        assertFalse(copy.isDone());
        client.remove().run();
        copy.join();
        assertEquals("\"-0.125\"", text.get());
        clipboard.copy(point, CoordinateClipboard.XYZ, Runnable::run, Runnable::run,
                () -> true, text::set, text::get).join();
        assertEquals(CoordinateText.command(point), text.get());
    }

    @Test void rejectStaleOwnersTruncationAndPlatformFailureThenAllowRetry() {
        assertThrows(CompletionException.class, () -> clipboard.copy(point, 0, Runnable::run, Runnable::run,
                () -> false, text::set, text::get).join());
        assertEquals("original", text.get());
        assertThrows(CompletionException.class, () -> clipboard.copy(point, 0, Runnable::run, Runnable::run,
                () -> true, value -> text.set(value.substring(0, 2)), text::get).join());
        assertThrows(CompletionException.class, () -> clipboard.copy(point, 2, Runnable::run, Runnable::run,
                () -> true, value -> { throw new IllegalStateException(); }, text::get).join());
        assertThrows(CompletionException.class, () -> clipboard.copy(point, 2, Runnable::run, Runnable::run,
                () -> true, text::set, () -> { throw new IllegalStateException(); }).join());
        assertThrows(CompletionException.class, () -> clipboard.copy(point, 2,
                task -> { throw new RejectedExecutionException(); }, Runnable::run,
                () -> true, text::set, text::get).join());
        clipboard.copy(point, 2, Runnable::run, Runnable::run, () -> true, text::set, text::get).join();
        assertEquals(point, CoordinateText.parse(point.space(), "-0.125", "80.5", text.get()));
    }

    @Test void aClippedNativeAxisCannotBecomeAnotherDestination() {
        assertThrows(CompletionException.class, () -> clipboard.copy(point, 1, Runnable::run, Runnable::run,
                () -> true, value -> text.set(value.substring(0, 2)), text::get).join());
        assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(text.get(), point, 1),
                "the OS retained " + text.get() + " after failed write verification");
    }

    @Test void everyAxisRoundTripsAndAllNonemptyPrefixesFailInBothConsumers() throws CommandSyntaxException {
        var large = CoordinateText.parse(point.space(), "123456", "-10^(10^100)+2", "TREE(3)-1");
        var base = CoordinateText.parse(new SpaceId("test:here"), "0", "1", "2");
        for (var selected : new GameplayPosition[]{point, large}) {
            var tokens = new String[3];
            var arguments = new String[3];
            for (int axis = 0; axis < 3; axis++) {
                clipboard.copy(selected, axis, Runnable::run, Runnable::run, () -> true, text::set, text::get).join();
                String complete = text.get();
                tokens[axis] = complete;
                var reader = new StringReader(complete);
                arguments[axis] = StringArgumentType.string().parse(reader);
                assertFalse(reader.canRead());
                assertEquals(new GameplayPosition(base.space(), axis == 0 ? selected.x() : base.x(),
                        axis == 1 ? selected.y() : base.y(), axis == 2 ? selected.z() : base.z()),
                        CoordinateText.paste(complete, base, axis));
                int index = axis;
                for (int length = 1; length < complete.length(); length++) {
                    String prefix = complete.substring(0, length);
                    assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(prefix, selected, index), prefix);
                    assertThrows(IllegalArgumentException.class, () -> CoordinateText.parse(point.space(), prefix, "1", "2"), prefix);
                    assertThrows(CommandSyntaxException.class, () -> StringArgumentType.string().parse(new StringReader(prefix)), prefix);
                }
            }
            assertEquals(selected, CoordinateText.parse(point.space(), tokens[0], tokens[1], tokens[2]));
            assertEquals(selected, CoordinateText.parse(point.space(), arguments[0], arguments[1], arguments[2]));
        }
    }
}
