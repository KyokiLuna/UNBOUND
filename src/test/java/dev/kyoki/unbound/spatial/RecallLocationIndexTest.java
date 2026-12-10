package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecallLocationIndexTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static GameplayPosition p(BigInteger x) { return GameplayPosition.blocks(SPACE,x,BigInteger.valueOf(70),BigInteger.ZERO); }
    @Test void findsNearestWithoutNarrowingAnEnormousAxis() {
        BigInteger far=BigInteger.TEN.pow(100);
        var index=new RecallLocationIndex();
        index.add(p(far)); index.add(p(far.add(BigInteger.valueOf(50))));
        assertEquals(p(far),index.nearest(p(far.add(BigInteger.ONE))).orElseThrow());
        assertEquals(p(far.add(BigInteger.valueOf(50))),index.nearest(p(far.add(BigInteger.valueOf(49)))).orElseThrow());
    }
    @Test void staysBoundedAndUsesMostRecentOtherDimensionAsFallback() {
        var index=new RecallLocationIndex();
        for(int i=0;i<100;i++)index.add(p(BigInteger.valueOf(i*100L)));
        assertEquals(32,index.locations().size());
        var other=GameplayPosition.blocks(new SpaceId("unbound:the_end"),BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO);
        assertEquals(p(BigInteger.valueOf(9900)),index.nearest(other).orElseThrow());
        assertFalse(index.add(p(BigInteger.valueOf(9901))),"nearby grounded ticks must not churn disk");
    }

    @Test void mixedChartHistoryRemembersEachSafeSpotAndRanksOffsetsInTheCurrentChart() {
        var tree = ExactInteger.parse("TREE(3)");
        var index = new RecallLocationIndex();
        var ordinary = p(BigInteger.ZERO);
        var left = GameplayPosition.blocks(SPACE, tree.subtract(ExactInteger.of(37)), tree.negate(), ExactInteger.ZERO);
        var right = left.offset(new PhysicalPosition(19, 0, 0));
        var scaled = GameplayPosition.blocks(SPACE, tree.shiftRight(3), tree.negate(), ExactInteger.ZERO);
        assertTrue(index.add(ordinary));
        assertTrue(index.add(left));
        assertFalse(index.add(left.offset(new PhysicalPosition(4, 0, 0))));
        assertTrue(index.add(right));
        assertTrue(index.add(scaled));
        assertEquals(ordinary, index.nearest(p(BigInteger.ONE)).orElseThrow());
        assertEquals(right, index.nearest(left.offset(new PhysicalPosition(12, 0, 0))).orElseThrow());
        assertEquals(scaled, index.nearest(scaled.offset(new PhysicalPosition(0, -50, 0))).orElseThrow());
        assertEquals(scaled, index.nearest(GameplayPosition.blocks(SPACE, tree.negate(), tree, ExactInteger.ZERO)).orElseThrow());
        assertEquals(List.of(ordinary, left, right, scaled), index.locations());
    }

    @Test void ranksOrdinarySafeSpotsFromBothSidesOfAGoogolplex() {
        var googolplex = ExactInteger.parse("10^(10^100)");
        var west = p(BigInteger.valueOf(7));
        var east = GameplayPosition.blocks(SPACE, BigInteger.valueOf(8), BigInteger.valueOf(70), BigInteger.valueOf(200));
        var index = new RecallLocationIndex();
        assertTrue(index.add(west));
        assertTrue(index.add(east));
        assertEquals(east, index.nearest(point(googolplex.add(ExactInteger.ONE))).orElseThrow());
        assertEquals(west, index.nearest(point(googolplex.negate())).orElseThrow());

        var nearby = point(googolplex.add(ExactInteger.of(16)));
        assertTrue(index.add(nearby));
        assertEquals(nearby, index.nearest(point(googolplex.add(ExactInteger.ONE))).orElseThrow());
    }

    @Test void sameSideProgressionRanksLegacyRadixAndCompactSafeSpotsWithoutExpanding() {
        var googolplex = ExactInteger.parse("10^(10^100)");
        var ordinary = p(BigInteger.valueOf(37));
        var legacy = point(ExactInteger.parse("2^(10^100)"));
        var nearby = point(googolplex.subtract(ExactInteger.of(16)));
        assertNull(legacy.x().absoluteBlock().asDecimal(), "the old radix point must exercise the mixed comparison path");

        for (var history : List.of(List.of(ordinary, legacy, nearby), List.of(nearby, legacy, ordinary))) {
            var index = new RecallLocationIndex();
            for (var spot : history) assertTrue(index.add(spot));
            assertEquals(nearby, index.nearest(point(googolplex)).orElseThrow());
        }
    }

    @Test void keepsFirstTieAndRanksWithCompleteFractionDenominators() {
        var googolplex = ExactInteger.parse("10^(10^100)");
        var third = ExactDecimal.ONE.divideSmall(3);
        var first = fractionalSpot(third, -5);
        var tied = fractionalSpot(ExactDecimal.ONE.subtract(ExactDecimal.of(2).divideSmall(3)), 5);
        var closer = fractionalSpot(ExactDecimal.parse("0.5"), 13);
        var index = new RecallLocationIndex();
        assertTrue(index.add(first));
        assertTrue(index.add(tied));
        assertEquals(first, index.nearest(point(googolplex)).orElseThrow());
        assertTrue(index.add(closer));
        assertEquals(closer, index.nearest(point(googolplex)).orElseThrow());
    }

    @Test void comparesSparseDecimalRunsWithoutExpandingTheirScale() {
        var googolplex = ExactInteger.parse("10^(10^100)");
        var tiny = ExactDecimal.parse("1e-(10^100)");
        var farther = fractionalSpot(ExactDecimal.ZERO, -5);
        var closer = fractionalSpot(tiny, 5);
        var index = new RecallLocationIndex();
        assertTrue(index.add(farther));
        assertTrue(index.add(closer));
        assertEquals(closer, index.nearest(point(googolplex)).orElseThrow());
    }

    private static GameplayPosition point(ExactInteger x) {
        return GameplayPosition.blocks(SPACE, x, ExactInteger.of(70), ExactInteger.ZERO);
    }

    private static GameplayPosition fractionalSpot(ExactDecimal fraction, int z) {
        var anchor = p(BigInteger.ZERO).offset(new PhysicalPosition(0, 0, z));
        return new GameplayPosition(SPACE, LogicalAxis.ofBlock(ExactInteger.ZERO, fraction), anchor.y(), anchor.z());
    }
}
