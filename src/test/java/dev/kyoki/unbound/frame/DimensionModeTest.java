package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

class DimensionModeTest {
    private static final Identifier KEY = new Identifier("pack:valley/deep");

    @Test void newWorldWaitsForItsOwnReplyBeforeAllowingPhysicalCopies() {
        var first = new DimensionMode();
        var next = new DimensionMode();
        assertTrue(first.blockNativeCopy(true));
        assertFalse(first.blockNativeCopy(false));
        var request = first.request();
        assertNotNull(request);
        assertNull(first.request());
        assertTrue(first.blockNativeCopy(false));
        var fresh = next.request();
        assertFalse(next.accept(request, KEY, KEY, false));
        assertFalse(next.accept(fresh, KEY, new Identifier("other:valley"), false));
        assertTrue(next.blockNativeCopy(true));
        assertTrue(next.accept(fresh, KEY, KEY, true));
        assertTrue(next.logical());
        assertFalse(next.accept(fresh, KEY, KEY, false));
        assertTrue(next.blockNativeCopy(true));
        assertNull(next.request());
    }

    @Test void confirmedNativeWorldKeepsVanillaClipboard() {
        var mode = new DimensionMode();
        assertFalse(mode.accept(UUID.randomUUID(), KEY, KEY, true));
        assertTrue(mode.accept(mode.request(), KEY, KEY, false));
        assertFalse(mode.logical());
        assertFalse(mode.blockNativeCopy(true));
        assertNull(mode.request());
    }
}
