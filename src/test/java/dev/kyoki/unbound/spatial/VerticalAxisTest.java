package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** P1.6: logical Y has its own sector and window and the same exactness as the horizontal axes. */
class VerticalAxisTest {
    private static final int Y = FrameConstants.Y_SECTOR_BLOCKS;

    @Test void negativeAndPositiveSectorEdgesUseFloorSemantics() {
        long[] blocks = {-Y - 1, -Y, -Y + 1, -1, 0, 1, Y - 1, Y, Y + 1, -64, 319};
        for (long block : blocks) {
            var axis = LogicalVerticalAxis.ofBlock(BigInteger.valueOf(block), 0);
            assertEquals(Math.floorDiv(block, (long) Y), axis.sector().toBigIntegerExact().longValueExact());
            assertEquals(Math.floorMod(block, Y), axis.block());
            assertEquals(BigInteger.valueOf(block), axis.absoluteBlock().toBigIntegerExact());
        }
    }

    @Test void rejectsNoncanonicalConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new LogicalVerticalAxis(BigInteger.ZERO, -1, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new LogicalVerticalAxis(BigInteger.ZERO, Y, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new LogicalVerticalAxis(BigInteger.ZERO, 0, BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class, () -> new LogicalVerticalAxis(BigInteger.ZERO, 0, BigDecimal.valueOf(-1, 3)));
        assertThrows(IllegalArgumentException.class, () -> LogicalVerticalAxis.ofBlock(BigInteger.ZERO, Double.NaN));
        assertThrows(NullPointerException.class, () -> LogicalVerticalAxis.ofBlock((BigInteger)null, 0));
    }

    @Test void hugeCoordinatesAreExactAndSeparateFromHorizontalSectorSize() {
        BigInteger huge = BigInteger.TEN.pow(100).negate().add(BigInteger.valueOf(7));
        var axis = LogicalVerticalAxis.ofBlock(huge, new BigDecimal(".125"));
        assertEquals(huge, axis.absoluteBlock().toBigIntegerExact());
        assertEquals(huge.shiftRight(Integer.numberOfTrailingZeros(Y)), axis.sector().toBigIntegerExact());
        assertNotEquals(FrameConstants.SECTOR_BLOCKS, LogicalVerticalAxis.SECTOR_BLOCKS);
        assertEquals(huge.add(BigInteger.TWO), axis.addBlocks(BigInteger.TWO).absoluteBlock().toBigIntegerExact());
    }

    @Test void windowProjectionIsExactAndRejectsOutsideValuesBeforeNarrowing() {
        var origin = new VerticalOrigin(BigInteger.TEN.pow(40).negate());
        for (double y : new double[]{-Y, -Y + .5, -64.0, -Double.MIN_VALUE, 0, Double.MIN_VALUE, 63.999, 319.5, Math.nextDown((double) Y)}) {
            var logical = origin.toLogical(y);
            assertEquals(y, origin.toPhysical(logical), "y=" + y);
            assertEquals(0, new BigDecimal(y).add(new BigDecimal(origin.sector().toBigIntegerExact().multiply(BigInteger.valueOf(Y))))
                    .compareTo(new BigDecimal(logical.absoluteBlock().toBigIntegerExact()).add(logical.fraction().toBigDecimalExact())));
        }
        assertThrows(IllegalArgumentException.class, () -> origin.toLogical(Y));
        assertThrows(IllegalArgumentException.class, () -> origin.toLogical(-Y - 1e-9));
        assertThrows(IllegalArgumentException.class, () -> origin.toLogical(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> origin.toLogical(Double.POSITIVE_INFINITY));
        var far = LogicalVerticalAxis.ofBlock(BigInteger.TEN.pow(60), 0);
        assertThrows(IllegalArgumentException.class, () -> origin.toPhysical(far));
    }

    @Test void vanillaDimensionHeightWindowFitsInsideTheVerticalWindow() {
        // LIMITS.md max-dimension-height: min_y in [-2032, 2031], min_y + height <= 2032.
        var origin = VerticalOrigin.zero();
        assertDoesNotThrow(() -> origin.toLogical(-2032));
        assertDoesNotThrow(() -> origin.toLogical(2031.999));
    }

    @Test void rebaseHysteresisAndShiftKeepLogicalYExact() {
        int threshold = FrameConstants.Y_REBASE_THRESHOLD_BLOCKS;
        assertEquals(Optional.empty(), VerticalOrigin.rebaseDisplacement(0));
        assertEquals(Optional.empty(), VerticalOrigin.rebaseDisplacement(threshold - 1e-6));
        assertEquals(Optional.empty(), VerticalOrigin.rebaseDisplacement(-threshold + 1e-6));
        assertEquals(Optional.of(Y), VerticalOrigin.rebaseDisplacement(threshold));
        assertEquals(Optional.of(-Y), VerticalOrigin.rebaseDisplacement(-threshold));
        assertEquals(Optional.of(2 * Y), VerticalOrigin.rebaseDisplacement(2.0 * Y + 3));
        assertThrows(IllegalArgumentException.class, () -> VerticalOrigin.rebaseDisplacement(Double.NaN));
        var random = new Random(0x59524542L);
        for (int i = 0; i < 20_000; i++) {
            var origin = new VerticalOrigin(new BigInteger(200, random).subtract(BigInteger.ONE.shiftLeft(199)));
            double y = (random.nextInt(2 * threshold) - threshold) + random.nextInt(1024) / 1024.0;
            if (Math.abs(y) < threshold) y = y >= 0 ? threshold : -threshold; // force a rebase
            var logical = origin.toLogical(y);
            int dy = VerticalOrigin.rebaseDisplacement(y).orElseThrow();
            var after = origin.shifted(dy);
            double newY = y - dy;
            assertTrue(Math.abs(newY) <= Y / 2.0, "re-centered |y|=" + newY);
            assertEquals(logical, after.toLogical(newY));
            assertEquals(after.shifted(-dy), origin);
        }
        assertThrows(IllegalArgumentException.class, () -> VerticalOrigin.zero().shifted(Y - 1));
    }
}
