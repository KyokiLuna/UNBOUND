package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * P1.5: logical <-> absolute <-> (sector, local) is exact. 100,000 seeded values per magnitude
 * {10^0, 10^6, 10^12, 10^30, 10^100}, both signs, on all three axes. The oracle for the split is
 * two's-complement shift/mask (sector sizes are powers of two), independent of GridMath's divide-and-fix.
 */
class LogicalMagnitudeFuzzTest {
    private static final int[] EXPONENTS = {0, 6, 12, 30, 100};
    private static final int SAMPLES = 100_000;
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");

    private static BigInteger sample(Random random, int exponent, int sign) {
        BigInteger bound = BigInteger.TEN.pow(exponent).multiply(BigInteger.TEN);
        BigInteger magnitude = new BigInteger(bound.bitLength() + 8, random).mod(bound);
        return sign < 0 ? magnitude.negate() : magnitude;
    }

    private static BigDecimal fraction(Random random) {
        // Exact binary fractions plus arbitrary exact doubles in [0, 1).
        return random.nextBoolean() ? BigDecimal.valueOf(random.nextInt(1024), 0).divide(BigDecimal.valueOf(1024))
                : new BigDecimal(random.nextDouble());
    }

    @Test void horizontalAxesRoundTripExactlyAtEveryMagnitude() {
        int sizeBits = Integer.numberOfTrailingZeros(FrameConstants.SECTOR_BLOCKS);
        BigInteger mask = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS - 1L);
        for (int axisIndex = 0; axisIndex < 2; axisIndex++) { // X then Z share LogicalAxis; distinct seeds
            for (int exponent : EXPONENTS) for (int sign : new int[]{-1, 1}) {
                var random = new Random(0x58_5A00L + axisIndex * 1_000_003L + exponent * 31L + sign);
                for (int i = 0; i < SAMPLES; i++) {
                    BigInteger absolute = sample(random, exponent, sign);
                    BigDecimal fraction = fraction(random);
                    var axis = LogicalAxis.ofBlock(absolute, fraction);
                    assertEquals(absolute, axis.absoluteBlock().toBigIntegerExact());
                    assertEquals(absolute.shiftRight(sizeBits), axis.sector().toBigIntegerExact());
                    assertEquals(absolute.and(mask).intValueExact(), axis.block());
                    assertEquals(0, fraction.compareTo(axis.fraction().toBigDecimalExact()));
                    assertEquals(axis, LogicalAxis.ofBlock(axis.absoluteBlock().toBigIntegerExact(), axis.fraction().toBigDecimalExact()));
                    assertEquals(axis, new LogicalAxis(axis.sector().toBigIntegerExact(), axis.block(), axis.fraction().toBigDecimalExact()));
                    // Adding and removing the same delta is an identity at any magnitude.
                    BigInteger delta = sample(random, exponent, -sign);
                    assertEquals(axis, axis.addBlocks(delta).addBlocks(delta.negate()));
                }
            }
        }
    }

    @Test void verticalAxisRoundTripsExactlyAtEveryMagnitude() {
        int sizeBits = Integer.numberOfTrailingZeros(FrameConstants.Y_SECTOR_BLOCKS);
        BigInteger mask = BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS - 1L);
        for (int exponent : EXPONENTS) for (int sign : new int[]{-1, 1}) {
            var random = new Random(0x59_0000L + exponent * 31L + sign);
            for (int i = 0; i < SAMPLES; i++) {
                BigInteger absolute = sample(random, exponent, sign);
                BigDecimal fraction = fraction(random);
                var axis = LogicalVerticalAxis.ofBlock(absolute, fraction);
                assertEquals(absolute, axis.absoluteBlock().toBigIntegerExact());
                assertEquals(absolute.shiftRight(sizeBits), axis.sector().toBigIntegerExact());
                assertEquals(absolute.and(mask).intValueExact(), axis.block());
                assertEquals(0, fraction.compareTo(axis.fraction().toBigDecimalExact()));
                BigInteger delta = sample(random, exponent, -sign);
                assertEquals(axis, axis.addBlocks(delta).addBlocks(delta.negate()));
            }
        }
    }

    @Test void framesProjectAndReturnExactlyAtEveryMagnitude() {
        for (int exponent : EXPONENTS) for (int sign : new int[]{-1, 1}) {
            var random = new Random(0x46_5200L + exponent * 31L + sign);
            for (int i = 0; i < SAMPLES; i++) {
                BigInteger x = sample(random, exponent, sign), y = sample(random, exponent, -sign), z = sample(random, exponent, sign);
                // Dyadic fractions (k/1024) are exactly representable, so the double round trip must be exact.
                BigDecimal fx = BigDecimal.valueOf(random.nextInt(1024)).divide(BigDecimal.valueOf(1024));
                BigDecimal fy = BigDecimal.valueOf(random.nextInt(1024)).divide(BigDecimal.valueOf(1024));
                BigDecimal fz = BigDecimal.valueOf(random.nextInt(1024)).divide(BigDecimal.valueOf(1024));
                var ax = LogicalAxis.ofBlock(x, fx);
                var az = LogicalAxis.ofBlock(z, fz);
                var ay = LogicalVerticalAxis.ofBlock(y, fy);
                var frame = new SimulationOrigin(SPACE, ax.sector().toBigIntegerExact(), az.sector().toBigIntegerExact());
                var vertical = new VerticalOrigin(ay.sector().toBigIntegerExact());
                var logical = new LogicalPosition(SPACE, ax, 0, az);
                var physical = frame.toPhysical(logical);
                assertEquals(ax.block() + fx.doubleValue(), physical.x());
                assertEquals(az.block() + fz.doubleValue(), physical.z());
                assertEquals(logical, frame.toLogical(physical));
                // blockKey carries the exact BigInteger identity back out.
                assertEquals(x, frame.blockKey(ax.block(), 0, az.block()).x().toBigIntegerExact());
                assertEquals(z, frame.blockKey(ax.block(), 0, az.block()).z().toBigIntegerExact());
                double physicalY = vertical.toPhysical(ay);
                assertEquals(ay.block() + fy.doubleValue(), physicalY);
                assertEquals(ay, vertical.toLogical(physicalY));
            }
        }
    }
}
