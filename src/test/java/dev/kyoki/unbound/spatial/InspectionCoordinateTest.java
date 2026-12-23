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

    @Test void quotedDataEscapesCannotAlterTheActionOrEscapeItsString() {
        var summon = "summon minecraft:marker ~ ~ ~ ";
        var set = "setblock ~ ~ ~ minecraft:stone";
        for (String invalid : new String[]{"\\u0073ummon minecraft:marker ~ ~ ~", "summon test:a \\u007e ~ ~",
                set + "\\u000a", set + "{x:\\u0000}", set + "{x:'\\u000'}", set + "{x:'\\u000g'}",
                summon + "{x:'\\u0027'}", summon + "{x:'\\u005c'}", summon + "{x:'\\u007e'}",
                summon + "{x:'\\u0020'}", summon + "{x:'\\u0022'}", summon + "{x:'broken}"}) {
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.parseInspectionAction(invalid), invalid);
            var copy = "/execute in test:flat run unbound inspect \"4\" \"5\" \"6\" \""
                    + invalid.replace("\\", "\\\\") + "\"";
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(copy, base, 0), invalid);
        }
        assertThrows(IllegalArgumentException.class, () -> CoordinateText.inspect(base, set + "\nsay hello"));
        assertThrows(IllegalArgumentException.class, () -> CoordinateText.inspect(base, set + "{x:\0}"));
    }

    @Test void escapedInspectionIsCompactAndRejectsEveryClippedPrefix() {
        String action = "summon test:entity ~ ~ ~ {Tag:'a\0b\n  c\\\\" + "u000a'}";
        var point = CoordinateText.parse(base.space(), "-10^(10^100)+1", "13/3", "TREE(3)-9");
        var copy = CoordinateText.inspect(point, action);
        assertEquals(point, CoordinateText.paste(copy, base, 2));
        assertTrue(copy.length() < 1024);
        for (int cut = 0; cut < copy.length(); cut++) {
            String prefix = copy.substring(0, cut);
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(prefix, base, 1));
        }
        var plain = "summon test:entity ~ ~ ~ {Tag:'Fox \ud83e\udd8a'}";
        assertEquals(plain, InspectionText.encode(plain));
        assertEquals(plain, CoordinateText.parseInspectionAction(plain));
    }
}
