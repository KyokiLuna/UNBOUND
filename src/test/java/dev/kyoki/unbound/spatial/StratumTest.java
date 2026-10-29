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

    @Test void touchingHalfOpenBandsAreVoidAndAContentBandCanLiveAtHugeLogicalY() {
        assertTrue(Stratum.VANILLA.physicalBand(BigInteger.ZERO, 320, 336).isEmpty());
        assertTrue(Stratum.VANILLA.physicalBand(BigInteger.ZERO, -80, -64).isEmpty());
        assertTrue(Stratum.VANILLA.physicalBand(BigInteger.TWO, -2032, 2032).isEmpty());
        assertTrue(Stratum.VANILLA.physicalBand(BigInteger.TWO.negate(), -2032, 2032).isEmpty());
        BigInteger sector = BigInteger.TEN.pow(100), origin = sector.multiply(BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS));
        var distantContent = new Stratum.Band(origin.subtract(BigInteger.valueOf(4)), origin.add(BigInteger.valueOf(12)));
        assertEquals(new Stratum.PhysicalBand(-4, 8), distantContent.physicalBand(sector, -8, 8).orElseThrow());
    }
}
