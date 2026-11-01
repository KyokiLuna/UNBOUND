package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.predicate.NumberRange;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalLocationCoordinatesTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @BeforeAll static void bootstrap() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }
    @Test void signedAxesAndPageOffsetsUseExactLogicalBounds() {
        var frame = FrameState.zero(SPACE).moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        assertTrue(LogicalLocationCoordinates.test(frame, false, 0, NumberRange.FloatRange.exactly(131077.5), 5.5));
        assertTrue(LogicalLocationCoordinates.test(frame, false, 2, NumberRange.FloatRange.exactly(-131068.75), 3.25));
        assertTrue(LogicalLocationCoordinates.test(frame, false, 1, NumberRange.FloatRange.atLeast(319), 63));
        assertFalse(LogicalLocationCoordinates.test(frame, false, 1, NumberRange.FloatRange.atLeast(319), 62.999));
        var below = frame.movedPages(-2);
        assertTrue(LogicalLocationCoordinates.test(below, false, 1, NumberRange.FloatRange.exactly(-193), 63));
    }
    @Test void symbolicOriginsNeverNarrowAndCanonicalYIsNotTranslatedTwice() {
        var huge = ExactInteger.parse("2^(10^100)");
        var frame = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge, -3);
        assertTrue(LogicalLocationCoordinates.test(frame, false, 0, NumberRange.FloatRange.atLeast(Double.MAX_VALUE), 17));
        assertTrue(LogicalLocationCoordinates.test(frame, false, 2, NumberRange.FloatRange.atMost(-Double.MAX_VALUE), -17));
        assertTrue(LogicalLocationCoordinates.test(frame, false, 1, NumberRange.FloatRange.atLeast(Double.MAX_VALUE), 63));
        assertTrue(LogicalLocationCoordinates.test(frame, true, 1, NumberRange.FloatRange.exactly(319), 319));
        assertFalse(LogicalLocationCoordinates.test(frame, true, 1, NumberRange.FloatRange.atLeast(319), 63));
        assertTrue(LogicalLocationCoordinates.test(frame, true, 0, NumberRange.FloatRange.atLeast(Double.MAX_VALUE), 17));
    }
    @Test void unconstrainedAndNonfiniteValuesRetainNativeRangeBehavior() {
        var frame = FrameState.zero(SPACE).movedPages(1);
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 63}) {
            assertEquals(NumberRange.FloatRange.ANY.test(value), LogicalLocationCoordinates.test(frame, false, 1, NumberRange.FloatRange.ANY, value));
            if (!Double.isFinite(value)) {
                var range = NumberRange.FloatRange.between(-5, 10);
                assertEquals(range.test(value), LogicalLocationCoordinates.test(frame, false, 1, range, value));
            }
        }
    }
}
