package dev.kyoki.unbound.spatial;

import static java.math.BigInteger.ONE;
import static java.math.BigInteger.TEN;
import static java.math.BigInteger.ZERO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class DecimalPowerTest {
    private static final BigInteger GOOGOL = TEN.pow(100);

    @Test void binaryGridStepsMatchExpandedFloorsAndCanonicalTerms() {
        for (int exponent : new int[]{97, 128, 4120}) {
            var e = BigInteger.valueOf(exponent);
            var power = TEN.pow(exponent);
            for (int multiplier : new int[]{-125, -64, -25, -6, -1, 1, 4, 15, 125, 1024}) {
                var c = BigInteger.valueOf(multiplier);
                for (int step : new int[]{1, 3, 4, 9, 17, 30, 31}) {
                    var width = ONE.shiftLeft(step);
                    for (var offset : new BigInteger[]{width.negate().subtract(ONE), ONE.negate(), ZERO,
                            ONE, width.subtract(ONE), width, ONE.shiftLeft(45).negate().add(ONE)}) {
                        var input = DecimalPower.of(c, e, offset, ONE);
                        var whole = c.multiply(power).add(offset);
                        var floor = input.floorDivMod(width);
                        var reference = whole.shiftRight(step);
                        var remainder = whole.subtract(reference.multiply(width));
                        assertEquals(remainder, floor.remainder());
                        assertEquals(reference, floor.quotient().tryMaterialize(20_000).orElseThrow());
                        assertEquals(DecimalPower.of(c, e, offset.subtract(remainder), width).terms(),
                                floor.quotient().terms());
                        // A quotient near the inline threshold can fold to ordinary and stay
                        // ordinary on reinflation. Equality and hashing must survive the fold.
                        var joined = floor.quotient().scale(width).add(remainder);
                        assertEquals(input, joined);
                        assertEquals(input.hashCode(), joined.hashCode());
                        assertEquals(whole, joined.tryMaterialize(20_000).orElseThrow());
                        if (!joined.isOrdinary()) assertEquals(input.terms(), joined.terms());
                        assertEquals(whole.shiftLeft(step), input.scale(width).tryMaterialize(20_000).orElseThrow());
                        assertEquals(DecimalPower.of(c.multiply(width), e, offset.multiply(width), ONE).terms(),
                                input.scale(width).terms());
                    }
                }
            }
        }
        // A non-unit denominator cannot use just the offset's low bits.
        var thirds = DecimalPower.of(ONE, GOOGOL, ONE.negate(), BigInteger.valueOf(3));
        var eight = BigInteger.valueOf(8);
        var split = thirds.floorDivMod(eight);
        assertEquals(BigInteger.valueOf(5), split.remainder());
        assertEquals(thirds.terms(), split.quotient().scale(eight).add(split.remainder()).terms());
    }

    @Test void compactSectorEighthsStayWithinAllocationBudget() {
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var sector = DecimalPower.powerOfTen(GOOGOL).subtract(ONE)
                .floorDivMod(ONE.shiftLeft(17)).quotient();
        var eight = BigInteger.valueOf(8);
        var seven = BigInteger.valueOf(7);
        var products = new DecimalPower[1024];
        for (int round = 0; round < 3; round++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < products.length; i++) {
                var split = sector.floorDivMod(eight);
                products[i] = split.quotient().scale(eight).add(seven);
            }
            long allocated = bean.getCurrentThreadAllocatedBytes() - before;
            for (var product : products) assertEquals(sector.terms(), product.terms());
            System.out.println("UNBOUND_SECTOR_EIGHTHS bytes per round trip=" + allocated / products.length);
            if (round == 2) assertTrue(allocated < 2048L * products.length, "sector split and join allocated " + allocated);
        }
    }

    @Test void normalizedGoogolplexArithmeticAgreesWithModularOracle() {
        var power = DecimalPower.powerOfTen(GOOGOL);
        assertEquals(power.terms(), DecimalPower.of(TEN, GOOGOL.subtract(ONE), ZERO, ONE).terms());
        assertEquals(power.terms(), power.subtract(ONE).add(ONE).terms());
        for (int size : new int[]{3, 8, 37, 192, 384, 131_072}) {
            var divisor = BigInteger.valueOf(size);
            var negative = power.negate().subtract(ONE);
            var positiveResidue = TEN.modPow(GOOGOL, divisor).negate().subtract(ONE).mod(divisor);
            var floor = negative.floorDivMod(divisor);
            assertEquals(positiveResidue, floor.remainder());
            assertEquals(negative.terms(), floor.quotient().scale(divisor).add(floor.remainder()).terms());
            var truncated = negative.divideAndRemainder(divisor.negate());
            var signedResidue = positiveResidue.signum() == 0 ? ZERO : positiveResidue.subtract(divisor);
            assertEquals(signedResidue, negative.remainder(divisor));
            assertEquals(signedResidue, truncated.remainder());
            assertEquals(negative.terms(), truncated.quotient().scale(divisor.negate()).add(signedResidue).terms());
        }
        var eighth = power.floorDivMod(BigInteger.valueOf(8)).quotient();
        assertEquals(power.terms(), eighth.scale(BigInteger.valueOf(8)).terms());
        assertEquals(power.scale(BigInteger.valueOf(9)).floorDivMod(BigInteger.valueOf(8)).quotient().terms(),
                power.tryAdd(eighth).orElseThrow().terms());
        assertEquals(ZERO, power.tryAdd(power.negate()).orElseThrow().ordinaryValue());
        var square = DecimalPower.powerOfTen(GOOGOL.shiftLeft(1));
        assertEquals(square.terms(), power.tryMultiply(power).orElseThrow().terms());
        assertEquals(square.subtract(ONE).terms(), power.add(ONE).tryMultiply(power.subtract(ONE)).orElseThrow().terms());
        assertTrue(power.tryMultiply(power.add(ONE)).isEmpty());
        var root = DecimalPower.powerOfTen(GOOGOL.shiftRight(1));
        assertEquals(root.terms(), power.sqrtExact().terms());
        var sixteenth = power.floorDivMod(BigInteger.valueOf(16)).quotient();
        assertEquals(root.floorDivMod(BigInteger.valueOf(4)).quotient().terms(), sixteenth.sqrtExact().terms());
        assertThrows(ArithmeticException.class, eighth::sqrtExact);
        assertThrows(ArithmeticException.class, () -> DecimalPower.of(ONE, GOOGOL, ZERO, BigInteger.valueOf(3)));
    }

    @Test void leadingAndLowSlicesStayExactAtAstronomicalIndices() {
        var power = DecimalPower.powerOfTen(GOOGOL);
        var head = DecimalPowerBinary.leadingMagnitude(power, 96);
        assertEquals(new BigInteger("33219280948873623478703194294893901758648313930245806120547563958159347766086252158501397433593701551"),
                power.bitLength());
        assertEquals(new BigInteger("ff648ac22cd3d64503ceb3b4", 16), head.bits());
        assertEquals(GOOGOL, power.lowestSetBit());
        assertEquals(head.bits(), power.tryBitSlice(head.bitLength().subtract(BigInteger.valueOf(96)), 96, 128).orElseThrow());
        assertEquals(BigInteger.valueOf(0xffff), power.subtract(ONE).tryBitSlice(GOOGOL.shiftRight(1), 16, 32).orElseThrow());
        // (10^GOOGOL - 1) / 3 has the low binary residue of -1/3 below the leading term.
        var divided = power.floorDivMod(BigInteger.valueOf(3)).quotient();
        var evenBit = GOOGOL.shiftRight(1);
        assertEquals(BigInteger.valueOf(0x5555), divided.tryBitSlice(evenBit, 16, 32).orElseThrow());
        assertEquals(BigInteger.valueOf(0xaaaa), divided.negate().tryBitSlice(evenBit.add(ONE), 16, 32).orElseThrow());
        assertEquals(DecimalPowerBinary.PrefixOrder.UNRESOLVED,
                DecimalPowerBinary.compareMagnitude(head, DecimalPowerBinary.leadingMagnitude(power.add(ONE), 96)));
        assertFalse(power.tryBitSlice(head.bitLength().shiftRight(1), 16, 32).isPresent());
    }

    @Test void finiteDyadicBoundaryAndAffineSlicesMatchBigInteger() {
        var exponent = BigInteger.valueOf(240);
        var expanded = TEN.pow(exponent.intValueExact());
        var denominator = BigInteger.valueOf(24);
        var compact = DecimalPower.powerOfTen(exponent).negate().add(BigInteger.valueOf(31)).floorDivMod(denominator).quotient();
        var numerator = expanded.negate().add(BigInteger.valueOf(31));
        var expected = numerator.subtract(numerator.mod(denominator)).divide(denominator).abs();
        var mask = ONE.shiftLeft(24).subtract(ONE);
        for (int first : new int[]{0, 8, 99, 236, 315, expected.bitLength() - 28}) {
            assertEquals(expected.shiftRight(first).and(mask), compact.tryBitSlice(BigInteger.valueOf(first), 24, 512).orElseThrow());
        }
        var atBoundary = expanded.bitLength() - exponent.intValueExact();
        assertEquals(expanded.shiftRight(exponent.intValueExact()),
                DecimalPowerBinary.leadingMagnitude(DecimalPower.powerOfTen(exponent), atBoundary).bits());
    }

    @Test void reusesOnlyTheSamePowerAtTheSamePrecisionWithinTheRetentionBudget() {
        var power = DecimalPowerBinary.powerOfTen(GOOGOL, 357);
        assertSame(power, DecimalPowerBinary.powerOfTen(new BigInteger(GOOGOL.toByteArray()), 357));
        assertNotEquals(power, DecimalPowerBinary.powerOfTen(GOOGOL, 613));
        var first = ONE.shiftLeft(32).add(BigInteger.valueOf(31));
        var second = ONE.shiftLeft(33);
        assertEquals(first.hashCode(), second.hashCode());
        var original = DecimalPowerBinary.powerOfTen(first, 128);
        assertNotEquals(original.scale(), DecimalPowerBinary.powerOfTen(second, 128).scale());
        assertEquals(original, DecimalPowerBinary.powerOfTen(first, 128));
        for (var exponent : new BigInteger[]{GOOGOL, ONE.shiftLeft(1024)}) {
            int precision = exponent.equals(GOOGOL) ? 1025 : 357;
            var uncached = DecimalPowerBinary.powerOfTen(exponent, precision);
            var repeated = DecimalPowerBinary.powerOfTen(exponent, precision);
            assertEquals(uncached, repeated);
            assertNotSame(uncached, repeated);
        }
    }

    @Test void concurrentSignedQuotientPrefixesMatchExpandedIntegersDuringEviction() throws Exception {
        var workers = Executors.newFixedThreadPool(3);
        try {
            var jobs = new ArrayList<Future<?>>();
            for (int worker = 0; worker < 3; worker++) {
                int start = worker;
                jobs.add(workers.submit(() -> {
                    var divisor = BigInteger.valueOf(24);
                    for (int i = start; i < start + 64; i++) {
                        int exponent = 512 + (i % 32) * 16;
                        var factor = BigInteger.valueOf(i % 2 == 0 ? 7 : -13);
                        var offset = BigInteger.valueOf(i - 32);
                        var numerator = TEN.pow(exponent).multiply(factor).add(offset);
                        var expected = numerator.subtract(numerator.mod(divisor)).divide(divisor).abs();
                        var compact = DecimalPower.of(factor, BigInteger.valueOf(exponent), offset, ONE)
                                .floorDivMod(divisor).quotient();
                        for (int width : new int[]{0, 96, 256, 1100}) {
                            var head = DecimalPowerBinary.leadingMagnitude(compact, width);
                            assertEquals(BigInteger.valueOf(expected.bitLength()), head.bitLength());
                            assertEquals(expected.shiftRight(expected.bitLength() - width), head.bits());
                        }
                    }
                }));
            }
            for (var job : jobs) job.get();
        } finally {
            workers.shutdownNow();
        }
    }
}
