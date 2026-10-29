package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StratumTest {
    @Test void vanillaBandIsAtItsLogicalHeightInEachIntersectingSlab() {
        assertEquals(new Stratum.PhysicalBand(-64, 320), Stratum.VANILLA.physicalBand(BigInteger.ZERO, -2032, 2032).orElseThrow());
        assertEquals(new Stratum.PhysicalBand(-2032, -1728), Stratum.VANILLA.physicalBand(BigInteger.ONE, -2032, 2032).orElseThrow());
        assertEquals(new Stratum.PhysicalBand(1984, 2032), Stratum.VANILLA.physicalBand(BigInteger.ONE.negate(), -2032, 2032).orElseThrow());
    }

    @Test void distantSlabsAreVoidWithoutNarrowingTheLogicalOrigin() {
        for (int sign : new int[]{-1, 1}) {
            assertTrue(Stratum.VANILLA.physicalBand(BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(sign)), -2032, 2032).isEmpty());
            assertTrue(Stratum.VANILLA.physicalBand(BigInteger.valueOf(488L * sign), -2032, 2032).isEmpty());
        }
        assertTrue(Stratum.VOID.physicalBand(BigInteger.ZERO, -2032, 2032).isEmpty());
    }

    @Test void clippedPhysicalBandNeverLeavesTheDimension() {
        assertEquals(new Stratum.PhysicalBand(0, 256), Stratum.VANILLA.physicalBand(BigInteger.ZERO, 0, 256).orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> Stratum.VANILLA.physicalBand(BigInteger.ZERO, 1, 0));
    }
}
