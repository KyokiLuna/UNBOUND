package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class LogicalProximityTest {
    private static final SpaceId SPACE = new SpaceId("test:recall");

    @Test void groundedPasteDoesNotBlockTheNextRecallSample() {
        var index = new RecallLocationIndex();
        var before = CoordinateText.parse(SPACE, "1000000000037.5", "75", "-1000000000018.5");
        var pasted = new GameplayPosition(SPACE, before.x(), before.y(),
                LogicalAxis.ofBlock(before.z().absoluteBlock(), ExactDecimal.parse("0." + "12".repeat(2200))));
        assertTrue(index.add(before));
        // The client replay spent multiple seconds per sample here. One second is the recall polling period.
        assertTimeout(Duration.ofSeconds(1), () -> assertFalse(index.add(pasted)));
        assertEquals(java.util.List.of(before), index.locations());
    }

    @Test void denseFractionsOnBothSidesOfTheSphereRetainTheLastDigit() {
        var center = CoordinateText.parse(SPACE, "0", "0", "0");
        var delta = BigDecimal.ONE.scaleByPowerOfTen(-4400);
        for (int sign : new int[]{-1, 1}) {
            var x = BigDecimal.valueOf(3).add(delta.multiply(BigDecimal.valueOf(sign)));
            var edge = CoordinateText.parse(SPACE, x.negate().toPlainString(), "4", "0");
            assertEquals(sign < 0, LogicalProximity.within(center, edge, 5));
            assertEquals(sign < 0, LogicalProximity.withinInclusive(edge, center, 5));
        }
        var exact = CoordinateText.parse(SPACE, "-3", "4", "0");
        assertTrue(LogicalProximity.withinInclusive(center, exact, 5));
        assertFalse(LogicalProximity.within(center, exact, 5));
    }

    @Test void crossingSignedSectorBoundariesMatchesIndependentDistance() {
        var random = new java.util.Random(71251);
        for (int i = 0; i < 120; i++) {
            var center = GameplayPosition.blocks(SPACE,
                    ExactInteger.of((i % 3 - 1L) * LogicalAxis.SECTOR_BLOCKS),
                    ExactInteger.of((i % 5 - 2L) * LogicalVerticalAxis.SECTOR_BLOCKS),
                    ExactInteger.of((1L - i % 3) * LogicalAxis.SECTOR_BLOCKS));
            int x = random.nextInt(129) - 64, y = random.nextInt(129) - 64, z = random.nextInt(129) - 64;
            var other = center.offset(new PhysicalPosition(x / 16.0, y / 16.0, z / 16.0));
            int square = x*x + y*y + z*z;
            assertEquals(square < 4096, LogicalProximity.within(center, other, 4));
            assertEquals(square <= 4096, LogicalProximity.withinInclusive(other, center, 4));
        }
    }
}
