package dev.kyoki.unbound.spatial;

import static java.math.BigInteger.ONE;
import static java.math.BigInteger.ZERO;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Signed sums of powers of two. This oracle has no pages, chart identifiers or production arithmetic. */
class DyadicReferenceTest {
    private static final class Sum {
        private final TreeMap<BigInteger, BigInteger> terms = new TreeMap<>();

        Sum add(BigInteger exponent, BigInteger coefficient) {
            if (exponent.signum() < 0) throw new IllegalArgumentException("Nonintegral power");
            while (coefficient.signum() != 0) {
                int carry = coefficient.getLowestSetBit();
                exponent = exponent.add(BigInteger.valueOf(carry));
                coefficient = coefficient.shiftRight(carry);
                var existing = terms.remove(exponent);
                if (existing == null) {
                    terms.put(exponent, coefficient);
                    break;
                }
                coefficient = coefficient.add(existing);
            }
            return this;
        }

        // If the least term remains, its coefficient is odd and higher powers cannot cancel it.
        boolean isZero() { return terms.isEmpty(); }

        Sum shift(BigInteger bits) {
            var result = new Sum();
            var carry = ZERO;
            var previous = ZERO;
            for (var term : terms.entrySet()) {
                var exponent = term.getKey();
                var target = exponent.add(bits);
                if (target.signum() >= 0) {
                    result.add(target, term.getValue());
                } else {
                    // Ascending exponents allow successive floors by powers of two.
                    carry = floor(carry, exponent.subtract(previous)).add(term.getValue());
                    previous = exponent;
                }
            }
            if (bits.signum() < 0) result.add(ZERO, floor(carry, bits.negate().subtract(previous)));
            return result;
        }

        private static BigInteger floor(BigInteger value, BigInteger gap) {
            // Beyond the last non-sign bit only 0 or -1 remains.
            return value.shiftRight(gap.min(BigInteger.valueOf(value.bitLength())).intValueExact());
        }

        BigInteger expand() {
            var result = ZERO;
            for (var term : terms.entrySet())
                result = result.add(term.getValue().shiftLeft(term.getKey().intValueExact()));
            return result;
        }
    }

    @Test void independentPredecessorsAndCancellation() {
        for (int k : new int[]{0, 1, 6, 8, 12, 16, 64, 100}) {
            var exponent = ONE.shiftLeft(k);
            var half = exponent.subtract(ONE);
            var direct = new Sum().add(exponent, ONE).add(ZERO, ONE.negate());
            var doubled = new Sum().add(half, ONE).add(half, ONE).add(ZERO, ONE.negate());
            if (k <= 16) {
                var expected = ONE.shiftLeft(1 << k).subtract(ONE);
                assertEquals(expected, direct.expand());
                assertEquals(expected, doubled.expand());
                var decreasing = new Sum();
                for (int i = (1 << k) - 1; i >= 0; i--) decreasing.add(BigInteger.valueOf(i), ONE);
                assertEquals(expected, decreasing.expand());
                assertTrue(decreasing.add(exponent, ONE.negate()).add(ZERO, ONE).isZero());
            }
            assertTrue(direct.add(half, ONE.negate()).add(half, ONE.negate()).add(ZERO, ONE).isZero());
            assertFalse(doubled.add(half, ONE.negate()).add(ZERO, ONE).isZero());
            assertTrue(doubled.add(half, ONE.negate()).isZero());
        }
    }

    @Test void signedShiftsPreserveTheLowCarry() {
        for (int n = -33; n <= 33; n++) {
            var sum = new Sum().add(ZERO, BigInteger.valueOf(n)).add(ONE, ONE).add(BigInteger.TWO, ONE.negate());
            var value = BigInteger.valueOf(n - 2);
            for (int bits : new int[]{-9, -4, -1, 0, 1, 4, 9}) {
                var expected = value.shiftLeft(bits);
                assertEquals(expected, sum.shift(BigInteger.valueOf(bits)).expand());
                assertEquals(expected, ExactInteger.of(value).shiftLeft(bits).toBigIntegerExact());
            }
        }
        assertNotEquals(ONE.negate().divide(BigInteger.valueOf(16)), new Sum().add(ZERO, ONE.negate()).shift(BigInteger.valueOf(-4)).expand());
    }

    @Test void compressedDistancesPreserveBorrowsAcrossEmptySpans() {
        for (int k : new int[]{6, 12, 16, 64, 100}) {
            var distance = ONE.shiftLeft(k);
            var shift = ExactInteger.ONE.shiftLeft(k);
            for (int sign : new int[]{1, -1}) {
                var top = BigInteger.valueOf(sign);
                for (int delta : new int[]{-1, 0, 1}) {
                    var low = BigInteger.valueOf(delta);
                    var sum = new Sum().add(ZERO, top).shift(distance).add(ZERO, low);
                    var actual = ExactInteger.of(sign).shiftLeft(shift).add(low);
                    for (int extra : new int[]{-1, 0, 1}) {
                        var bits = distance.add(BigInteger.valueOf(extra));
                        var expected = sum.shift(bits.negate()).expand();
                        var result = actual.shiftRight(shift.add(BigInteger.valueOf(extra)));
                        if (k <= 16) assertEquals(top.shiftLeft(1 << k).add(low).shiftRight((1 << k) + extra), expected);
                        assertEquals(ExactInteger.of(expected), result);
                    }
                }
            }
        }
    }

    @Test void chunkAndRegionFloorsAcrossSignedPageEdges() {
        var space = new SpaceId("unbound:dyadic");
        for (var exponent : new BigInteger[]{BigInteger.valueOf(63), ONE.shiftLeft(8), ONE.shiftLeft(12),
                ONE.shiftLeft(16), ONE.shiftLeft(64), ONE.shiftLeft(100)}) {
            var power = ExactInteger.ONE.shiftLeft(ExactInteger.of(exponent));
            for (int direction : new int[]{1, -1}) {
                var x = power.add(BigInteger.valueOf(-direction));
                for (int step = -1; step <= 1; step++, x = x.add(BigInteger.valueOf(direction))) {
                    int delta = direction * step;
                    var block = new LogicalBlockKey(space, x, 0, x.negate());
                    var chunk = LogicalChunkKey.containing(block);
                    var address = chunk.regionAddress();
                    int localX = check(exponent, 1, delta, x, chunk.x(), address.region().x(), address.localX());
                    int localZ = check(exponent, -1, -delta, block.z(), chunk.z(), address.region().z(), address.localZ());
                    assertEquals(block, chunk.block(localX, 0, localZ));
                }
            }
        }
    }

    private static int check(BigInteger exponent, int sign, int delta, ExactInteger block,
                             ExactInteger chunk, ExactInteger region, int regionLocal) {
        var coefficient = BigInteger.valueOf(sign);
        var expected = new Sum().add(exponent, coefficient).add(ZERO, BigInteger.valueOf(delta));
        for (int bits : new int[]{0, 4, 9}) {
            var observed = bits == 0 ? block : bits == 4 ? chunk : region;
            var shifted = expected.shift(BigInteger.valueOf(-bits));
            if (exponent.bitLength() <= 17) assertEquals(shifted.expand(), observed.toBigIntegerExact());
            // Cancel the large term via two half powers, without expanding it or using a production floor.
            var half = exponent.subtract(BigInteger.valueOf(bits + 1));
            var offset = shifted.add(half, coefficient.negate()).add(half, coefficient.negate()).expand();
            var halfPower = ExactInteger.pow2(ExactInteger.of(half));
            var signed = sign > 0 ? halfPower : halfPower.negate();
            assertEquals(ExactInteger.of(offset), observed.subtract(signed).subtract(signed));
        }
        assertEquals(Math.floorMod(Math.floorDiv(delta, 16), 32), regionLocal);
        int local = Math.floorMod(delta, 16);
        assertEquals(local, GridMath.split(block, 16).offset());
        return local;
    }
}
