package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CoordinatePasteTest {
    private final GameplayPosition base = CoordinateText.parse(new SpaceId("test:base"), "-0.125", "80.75", "1/3");

    @Test void completeCommandSurvivesPastBothClipboardAndChatThresholds() {
        var literal = new BigInteger(180000, new Random(20261222)).setBit(179999);
        var point = new GameplayPosition(new SpaceId("test:other"),
                LogicalAxis.ofBlock(ExactInteger.of(literal.negate()), ExactDecimal.ONE.divideSmall(3)),
                LogicalVerticalAxis.ofBlock(ExactInteger.parse("TREE(3)-1"), ExactDecimal.parse("0.875")),
                LogicalAxis.ofBlock(ExactInteger.of(literal), ExactDecimal.parse("1e-1000000")));
        String command = CoordinateText.command(point);
        assertTrue(command.length() > 65536, "exercise real clipboard descriptors exceeding the old file threshold");
        assertEquals(point, CoordinateText.paste(command, base, 0));
        for (int size : new int[]{255, 256, 257, 65535, 65536, 65537, command.length() - 1})
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(command.substring(0, size), base, 0));
    }

    @Test void oneArgumentReplacesOnlyTheAxisSelectedWhenPasting() {
        var input = CoordinateText.parse(base.space(), "2^(2147483648)+9", "-0.0625", "10^(10^100)");
        assertEquals(new GameplayPosition(base.space(), input.x(), base.y(), base.z()),
                CoordinateText.paste(CoordinateText.axis(input, 0), base, 0));
        assertEquals(new GameplayPosition(base.space(), base.x(), input.y(), base.z()),
                CoordinateText.paste(CoordinateText.axis(input, 1), base, 1));
        assertEquals(new GameplayPosition(base.space(), base.x(), base.y(), input.z()),
                CoordinateText.paste(CoordinateText.axis(input, 2), base, 2));
    }

    @Test void onlyExactClipboardGrammarIsAccepted() {
        String copy = CoordinateText.command(base);
        for (String bad : new String[]{copy + " extra", copy + "\n" + copy, copy.replace("unbound tp", "say"),
                copy.replace("test:base", "test:base run say x"), "/tp 1 2 3", "1 2 3",
                "\"80\"\"", "\"\"80\"\"", "\"80\" \"1\"", "\" 80\"", "\"80 \"", "80\"", "\"80.0\"", "\"80…\"",
                "2^9999999", "integer[bits=123]", "0.333…", "123.", "../saved.txt", "", " 80", "1e9999"}) {
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(bad, base, 0), bad);
        }
    }
}
