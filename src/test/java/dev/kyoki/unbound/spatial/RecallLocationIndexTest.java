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
}
