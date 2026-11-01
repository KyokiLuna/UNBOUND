package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SeaLevelProjectionTest {
    @Test void nativePlaneMovesByPagesAndOnlyCheckedLocalDifferencesBecomeIntegers() {
        assertEquals(63, SeaLevelProjection.project(VerticalOrigin.zero(), 63, -768, 768));
        assertEquals(-193, SeaLevelProjection.project(VerticalOrigin.zero().shiftedPages(1), 63, -768, 768));
        assertEquals(319, SeaLevelProjection.project(VerticalOrigin.zero().shiftedPages(-1), 63, -768, 768));
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        assertEquals(-802, SeaLevelProjection.project(new VerticalOrigin(huge), 63, -768, 768));
        assertEquals(802, SeaLevelProjection.project(new VerticalOrigin(huge.negate()), 63, -768, 768));
    }

    @Test void boundedRepresentativesPreserveEveryAuditedNativeOffsetComparison() {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        for (int[] window : new int[][]{{-768, 768}, {-2032, 2032}})
            for (var sector : new ExactInteger[]{ExactInteger.ZERO, ExactInteger.ONE, ExactInteger.ONE.negate(), huge, huge.negate()})
                for (int page : new int[]{0, 1, 7}) {
                    var frame = new VerticalOrigin(sector, page);
                    int sea = SeaLevelProjection.project(frame, 63, window[0], window[1]);
                    var exactSea = ExactInteger.of(63).subtract(frame.originBlock());
                    for (int y : new int[]{window[0], window[0] + 33, -1, 0, window[1] - 34, window[1] - 1})
                        for (int offset = -33; offset <= 10; offset++) {
                            int expected = Integer.signum(ExactInteger.of(y).compareTo(exactSea.add(ExactInteger.of(offset))));
                            assertEquals(expected, Integer.signum(Integer.compare(y, sea + offset)),
                                    "native sea-relative predicates must retain their exact ordering");
                        }
                }
    }
}
