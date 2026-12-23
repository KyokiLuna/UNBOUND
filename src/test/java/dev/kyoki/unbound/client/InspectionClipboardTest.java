package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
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
