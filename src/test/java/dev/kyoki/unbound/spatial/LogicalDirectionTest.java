package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class LogicalDirectionTest {
    @Test void sparseDirectionsWorkBeyondJavaBigIntegerBitAddressing() {
        SpaceId space=new SpaceId("unbound:overworld");
        ExactInteger enormous=ExactInteger.parse("2^(10^100)");
        var from=new GameplayPosition(space,new LogicalAxis(ExactInteger.ZERO,0,ExactDecimal.ZERO),new LogicalVerticalAxis(ExactInteger.ZERO,0,ExactDecimal.ZERO),new LogicalAxis(ExactInteger.ZERO,0,ExactDecimal.ZERO));
        var to=new GameplayPosition(space,new LogicalAxis(enormous,0,ExactDecimal.ZERO),from.y(),new LogicalAxis(enormous.multiply(ExactInteger.TWO),0,ExactDecimal.ZERO));
        assertEquals(new LogicalDirection(.5,1),LogicalDirection.between(from,to));
        assertEquals(new LogicalDirection(-.5,-1),LogicalDirection.between(to,from));
    }
    @Test void enormousTargetsYieldBoundedSignedDirectionsWithoutNarrowingTheRadius() {
        SpaceId space = new SpaceId("unbound:overworld");
        BigInteger n = BigInteger.TEN.pow(100);
        var from = GameplayPosition.blocks(space, n, BigInteger.ZERO, n);
        var to = GameplayPosition.blocks(space, n.negate(), BigInteger.ZERO, n.add(n.multiply(BigInteger.valueOf(4))));
        assertEquals(new LogicalDirection(-0.5, 1), LogicalDirection.between(from, to));
        assertEquals(new LogicalDirection(0, 0), LogicalDirection.between(from, from));
    }

    @Test void lodestoneDirectionUsesItsBlockCenterForAPlayerStandingAtVoxelCenter() {
        SpaceId space = new SpaceId("unbound:overworld");
        BigInteger n = BigInteger.TEN.pow(100);
        var from = new GameplayPosition(space, LogicalAxis.ofBlock(n, new BigDecimal("0.5")), LogicalVerticalAxis.ofBlock(BigInteger.ZERO, BigDecimal.ZERO), LogicalAxis.ofBlock(n, new BigDecimal("0.5")));
        var target = GameplayPosition.blocks(space, n.add(BigInteger.valueOf(5)), BigInteger.ZERO, n.subtract(BigInteger.valueOf(5)));
        assertEquals(new LogicalDirection(1, -1), LogicalDirection.toBlockCenter(from, target));
    }
}
