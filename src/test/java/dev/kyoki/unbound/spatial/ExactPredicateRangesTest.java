package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ExactPredicateRangesTest {
    @Test void coordinateRangesRemainInclusiveWithSignedFractionalBoundaries() {
        assertTrue(ExactPredicateRanges.test(ExactDecimal.parse("-23.5"), -23.5, 7.0));
        assertFalse(ExactPredicateRanges.test(ExactDecimal.parse("-23.50000000000000000001"), -23.5, 7.0));
        assertTrue(ExactPredicateRanges.test(ExactDecimal.of(7), -23.5, 7.0));
        assertFalse(ExactPredicateRanges.test(ExactDecimal.parse("7.00000000000000000001"), -23.5, 7.0));
    }
    @Test void exactNormsPreserveNativeInclusiveDistanceRangesWithoutSquareRoots() {
        assertTrue(ExactPredicateRanges.norm(ExactDecimal.of(3), ExactDecimal.ZERO, ExactDecimal.of(-4), 5.0, 5.0));
        assertFalse(ExactPredicateRanges.norm(ExactDecimal.of(3), ExactDecimal.ONE, ExactDecimal.of(-4), null, 5.0));
        assertTrue(ExactPredicateRanges.norm(ExactDecimal.of(7000), ExactDecimal.ZERO, ExactDecimal.ZERO, 7000.0, null));
        assertFalse(ExactPredicateRanges.norm(ExactDecimal.parse("6999.999999999999999999"), ExactDecimal.ZERO, ExactDecimal.ZERO, 7000.0, null));
    }
    @Test void symbolicDistancesCompareFiniteBoundsWithoutNarrowingOrExpandingTheRadius() {
        var huge = ExactDecimal.of(ExactInteger.parse("2^(10^100)"));
        assertTrue(ExactPredicateRanges.test(huge, 7000.0, null));
        assertFalse(ExactPredicateRanges.test(huge, null, Double.MAX_VALUE));
        assertTrue(ExactPredicateRanges.norm(huge, huge.negate(), huge, 7000.0, null));
        assertFalse(ExactPredicateRanges.norm(huge, ExactDecimal.ZERO, ExactDecimal.ZERO, null, Double.MAX_VALUE));
        var small = huge.add(ExactDecimal.of(3)).subtract(huge);
        assertTrue(ExactPredicateRanges.norm(small, ExactDecimal.ZERO, ExactDecimal.of(4), 5.0, 5.0));
    }

    @Test void finiteTravelBoundsResolveDisplacementsBetweenNamedAndOrdinaryCharts() {
        var named = ExactDecimal.of(ExactInteger.parse("TREE(3)-37"));
        assertTrue(ExactPredicateRanges.norm(named, ExactDecimal.ZERO, ExactDecimal.ONE, 7000.0, null));
        assertFalse(ExactPredicateRanges.norm(ExactDecimal.ONE, named.negate(), ExactDecimal.ZERO, null, Double.MAX_VALUE));
        assertTrue(ExactPredicateRanges.norm(named, named, named, null, Double.POSITIVE_INFINITY));
        assertFalse(ExactPredicateRanges.norm(named, named, named, Double.NEGATIVE_INFINITY, null));
    }
}
