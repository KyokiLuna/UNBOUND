package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class InspectionCoordinateTest {
    private final GameplayPosition base = CoordinateText.parse(new SpaceId("test:start"), "1", "2", "3");

    @Test void pasteReadsTheInspectedDestinationWithoutExecutingTheAction() {
        String copy = "/execute in test:flat run unbound inspect \"-0.125\" \"80.5\" \"2\" \"summon minecraft:marker ~ ~ ~\"";
        assertEquals(CoordinateText.parse(new SpaceId("test:flat"), "-0.125", "80.5", "2"),
                CoordinateText.paste(copy, base, 0));
        for (String invalid : new String[]{copy + " extra", copy.substring(0, copy.length() - 1),
                copy.replace("summon minecraft:marker ~ ~ ~", "say hi"),
                copy.replace("~ ~ ~", "~ ~ ~1"), copy.replace("~ ~ ~", "1 2 3")})
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(invalid, base, 0));
    }
}
