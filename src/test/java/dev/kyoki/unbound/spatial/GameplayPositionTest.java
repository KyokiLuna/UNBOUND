package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GameplayPositionTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void allThreeAxesRemainExactThroughTenToTheHundred() {
        for (int power : new int[]{0,12,30,100}) for (int sign : new int[]{-1,1}) {
            BigInteger n = BigInteger.TEN.pow(power).multiply(BigInteger.valueOf(sign));
            GameplayPosition p = GameplayPosition.blocks(SPACE, n.subtract(BigInteger.ONE), n, n.add(BigInteger.ONE));
            var physical = p.project(p.centeredSectorX(),p.centeredSectorY(),p.centeredSectorZ());
            assertEquals(p, GameplayPosition.capture(SPACE,p.centeredSectorX(),p.centeredSectorY(),p.centeredSectorZ(),physical.x(),physical.y(),physical.z()));
            assertTrue(Math.abs(physical.x()) <= LogicalAxis.SECTOR_BLOCKS/2);
            assertTrue(Math.abs(physical.y()) <= LogicalVerticalAxis.SECTOR_BLOCKS/2);
        }
    }

    @Test void negativeFractionSurvivesFrameCapture() {
        BigInteger n = BigInteger.TEN.pow(100).negate();
        var p = GameplayPosition.capture(SPACE,n,n,n,-1.25,-17.5,0.125);
        assertEquals(new BigDecimal("0.75"),p.x().fraction().toBigDecimalExact());
        assertEquals(new BigDecimal("0.5"),p.y().fraction().toBigDecimalExact());
        assertEquals(new PhysicalPosition(-1.25,-17.5,0.125),p.project(n,n,n));
        assertThrows(IllegalArgumentException.class,()->p.project(BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO));
    }
}
