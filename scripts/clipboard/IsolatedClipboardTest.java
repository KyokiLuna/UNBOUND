package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.util.Clipboard;
import org.junit.jupiter.api.Test;

class IsolatedClipboardTest {
    @Test void exactSelectionSurvivesNativeClipboardAndIndependentReader() throws Exception {
        String display = System.getenv("DISPLAY");
        assertTrue(display != null && display.matches(":[0-9]+"));
        long server = Long.parseLong(System.getenv("UNBOUND_XVFB_PID"));
        assertEquals(System.getenv("UNBOUND_XVFB_DISPLAY"), display);
        assertTrue(ProcessHandle.of(server).orElseThrow().info().command().orElseThrow().endsWith("/Xvfb"));
        assertNull(System.getenv("WAYLAND_DISPLAY"));
        assertTrue(glfwInit());
        try {
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            glfwWindowHint(GLFW_CLIENT_API, GLFW_NO_API);
            long window = glfwCreateWindow(32, 32, "UNBOUND private clipboard", 0, 0);
            assertNotEquals(0L, window);
            var clipboard = new Clipboard();
            var space = new SpaceId("test:x11");
            var base = CoordinateText.parse(space, "1", "2", "3");
            var shortPoint = CoordinateText.parse(space, "-0.125", "81.5", "13/3");
            // Simulate a writer losing the fractional suffix before the native clipboard takes ownership.
            assertThrows(CompletionException.class, () -> CoordinateClipboard.SHARED.copy(shortPoint, 1,
                    Runnable::run, Runnable::run, () -> true,
                    text -> clipboard.setClipboard(window, text.substring(0, text.indexOf('.'))),
                    () -> clipboard.getClipboard(window, null)).join());
            String clipped = readSelection();
            assertEquals("\"81", clipped);
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(clipped, base, 1));
            var huge = CoordinateText.parse(space, "TREE(3)-1", "-10^(10^100)+1", "4." + "12".repeat(2200));
            assertTrue(CoordinateText.command(huge).length() > 65536);
            for (var point : new GameplayPosition[]{shortPoint, huge}) {
                for (int axis = -1; axis <= 2; axis++) {
                    String expected = axis == -1 ? CoordinateText.command(point) : CoordinateText.quotedAxis(point, axis);
                    int length = CoordinateClipboard.SHARED.copy(point, axis, Runnable::run, Runnable::run,
                            () -> true, text -> clipboard.setClipboard(window, text),
                            () -> clipboard.getClipboard(window, null)).join();
                    assertEquals(expected.length(), length);
                    String actual = readSelection();
                    assertEquals(expected, actual);
                    var parsed = CoordinateText.paste(actual, base, axis);
                    var destination = axis == -1 ? point : new GameplayPosition(space,
                            axis == 0 ? point.x() : base.x(), axis == 1 ? point.y() : base.y(),
                            axis == 2 ? point.z() : base.z());
                    assertEquals(destination, parsed);
                    if (axis >= 0) {
                        for (int cut : new int[]{1, actual.length() - 1, 255, 256, 65535, 65536, 65537}) {
                            if (cut >= actual.length()) continue;
                            int selected = axis;
                            String partial = actual.substring(0, cut);
                            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(partial, base, selected));
                        }
                    }
                    System.out.println("Independent X11 clipboard axis " + axis + " characters " + length);
                }
            }
        } finally {
            glfwTerminate();
        }
    }

    private static String readSelection() throws Exception {
        var file = Files.createTempFile("unbound-xclip-", ".txt");
        try {
            var reader = new ProcessBuilder("xclip", "-selection", "clipboard", "-out")
                    .redirectOutput(file.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try {
                long start = System.nanoTime();
                while (!reader.waitFor(5, TimeUnit.MILLISECONDS)) {
                    glfwPollEvents();
                    if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(10)) fail("Clipboard timed out");
                }
                assertEquals(0, reader.exitValue());
                return Files.readString(file, StandardCharsets.UTF_8);
            } finally {
                if (reader.isAlive()) reader.destroyForcibly();
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
