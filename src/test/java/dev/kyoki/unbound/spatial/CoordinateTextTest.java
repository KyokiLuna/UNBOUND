package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class CoordinateTextTest {
    private static final SpaceId SPACE = new SpaceId("test:other");

    @Test void negativeSubBlockAndReducedRationalsRetainTheirFloorAndResidual() {
        var point = CoordinateText.parse(SPACE, "-0.125", "-13/3", "2^(2147483648)+37");
        assertEquals(ExactInteger.ONE.negate(), point.x().absoluteBlock());
        assertEquals(ExactDecimal.parse("0.875"), point.x().fraction());
        assertEquals(ExactInteger.of(-5), point.y().absoluteBlock());
        assertEquals(ExactDecimal.of(2), point.y().fraction().multiplySmall(3));
        assertEquals(ExactInteger.pow2(ExactInteger.of(2147483648L)).add(ExactInteger.of(37)), point.z().absoluteBlock());
        assertEquals("-0.125", CoordinateText.axis(point, 0));
        roundTrip(point);
    }

    @Test void compactTextPreservesIndependentHugeFloorsAndFractions() {
        var point = new GameplayPosition(SPACE,
                LogicalAxis.ofBlock(ExactInteger.parse("-10^(10^100)+2"), ExactDecimal.ONE.divideSmall(3)),
                LogicalVerticalAxis.ofBlock(ExactInteger.parse("-TREE(3)/8-1"), ExactDecimal.parse("0.875")),
                LogicalAxis.ofBlock(ExactInteger.parse("2^(2147483648)+37"), ExactDecimal.parse("1e-1000000")));
        roundTrip(point);
        for (int i = 0; i < 3; i++) {
            String token = CoordinateText.axis(point, i);
            assertTrue(token.length() < 2048, "never expand the absolute magnitude");
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.parse(SPACE,
                    token.substring(0, token.length()-1), "0", "0"));
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.parse(SPACE, token+"A", "0", "0"));
        }
    }

    @Test void sparseDecimalsCrossTheOldFileThresholdWithoutPathsOrRounding() {
        for (int size : new int[]{65535, 65536, 65537}) {
            var point = new GameplayPosition(SPACE, LogicalAxis.ofBlock(ExactInteger.of(-1),
                    ExactDecimal.parse("1e-" + (size-2))), LogicalVerticalAxis.ofBlock(ExactInteger.ZERO, 0),
                    LogicalAxis.ofBlock(ExactInteger.ZERO, 0));
            assertTrue(CoordinateText.axis(point, 0).length() < 256);
            roundTrip(point);
        }
    }

    @Test void previewsAndIncompleteValuesFailParsing() {
        for (String invalid : new String[]{"…", "-1.2…", "integer[bits=123]", "2/0", "3.2.1", "ub1_",
                "/path/to/coordinate.txt", "0 1 2", "1e", "3/4/7", ""}) {
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.parse(SPACE, invalid, "1", "2"), invalid);
        }
    }

    private static void roundTrip(GameplayPosition point) {
        String[] tokens = new String[3];
        for (int i = 0; i < 3; i++) {
            tokens[i] = CoordinateText.axis(point, i);
            assertTrue(tokens[i].matches("[A-Za-z0-9_+.-]+"), "one unquoted Brigadier argument");
        }
        assertEquals(point, CoordinateText.parse(SPACE, tokens[0], tokens[1], tokens[2]));
        assertEquals("/execute in test:other run unbound tp \"" + String.join("\" \"", tokens) + "\"", CoordinateText.command(point));
    }
}
