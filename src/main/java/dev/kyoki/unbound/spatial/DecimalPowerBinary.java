package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;

import static java.math.BigInteger.ONE;
import static java.math.BigInteger.TEN;
import static java.math.BigInteger.TWO;
import static java.math.BigInteger.ZERO;

/** Certified leading binary bits of a compact affine decimal-power integer. */
final class DecimalPowerBinary {
    enum PrefixOrder { LESS, GREATER, EQUAL, UNRESOLVED }

    record Head(BigInteger bitLength, int width, BigInteger bits) {
        Head {
            if (width < 0 || bitLength.compareTo(BigInteger.valueOf(width)) < 0
                    || bits.signum() < 0 || bits.bitLength() != width) {
                throw new IllegalArgumentException("Invalid leading binary bits");
            }
        }
    }

    /** Closed interval with each mantissa multiplied by the exact binary scale. */
    record Interval(BigInteger lower, BigInteger upper, BigInteger scale) {
        static Interval exact(BigInteger value) { return new Interval(value, value, ZERO); }
    }

    private static final BigInteger FIVE = BigInteger.valueOf(5);
    private record Power(BigInteger exponent, int precision, Interval interval) { }
    private static final AtomicReferenceArray<Power> POWERS = new AtomicReferenceArray<>(32);
    private static final int RETAINED_BITS = 1024;
    private DecimalPowerBinary() { }

    static Head leadingMagnitude(DecimalPower value, int requestedWidth) {
        if (requestedWidth < 0) throw new IllegalArgumentException("Negative leading width");
        var t = value.terms();
        int sign = value.signum();
        if (sign == 0) return new Head(ZERO, 0, ZERO);
        if (t.coefficient().signum() == 0) {
            var ordinary = t.offset().abs();
            int width = Math.min(requestedWidth, ordinary.bitLength());
            return new Head(BigInteger.valueOf(ordinary.bitLength()), width, ordinary.shiftRight(ordinary.bitLength() - width));
        }
        var direction = BigInteger.valueOf(sign);
        var magnitude = new DecimalPower.Terms(t.coefficient().multiply(direction), t.exponent(),
                t.offset().multiply(direction), t.denominator());
        var trailing = valuationTwo(magnitude);
        // The exponent bit length gives a useful starting precision. The enclosure decides when it is sufficient.
        int initial = Math.addExact(Math.addExact(requestedWidth, t.exponent().bitLength()), 24);
        for (int precision = initial; ; precision = Math.addExact(precision, Math.max(32, precision / 2))) {
            var enclosure = enclose(magnitude, precision);
            if (enclosure.lower().signum() <= 0) continue;
            var lowerLength = enclosure.scale().add(BigInteger.valueOf(enclosure.lower().bitLength()));
            var upperLength = enclosure.scale().add(BigInteger.valueOf(enclosure.upper().bitLength()));
            if (!lowerLength.equals(upperLength)) {
                if (!upperLength.equals(lowerLength.add(ONE)) || trailing.compareTo(lowerLength) < 0) continue;
                // The only multiple of 2^lowerLength in this enclosure is the power of two at its boundary.
                lowerLength = upperLength;
            }
            int width = lowerLength.min(BigInteger.valueOf(requestedWidth)).intValueExact();
            if (width == 0) return new Head(lowerLength, 0, ZERO);
            BigInteger discarded = lowerLength.subtract(BigInteger.valueOf(width));
            BigInteger division = discarded.subtract(enclosure.scale());
            // When the magnitude is exactly divisible here, the scaled result is an integer.
            // Rounding the lower endpoint upward then avoids endlessly approaching a prefix boundary from below.
            var low = scaleDown(enclosure.lower(), division, trailing.compareTo(discarded) >= 0);
            var high = scaleDown(enclosure.upper(), division, false);
            if (low.equals(high)) return new Head(lowerLength, width, low);
        }
    }

    static BigInteger lowestSetBit(DecimalPower value) {
        if (value.isOrdinary()) return BigInteger.valueOf(value.ordinaryValue().getLowestSetBit());
        if (value.signum() == 0) return ONE.negate();
        return valuationTwo(value.terms());
    }

    /**
     * Return an exact magnitude slice when a compact method or the caller's finite work allowance covers it.
     * An empty result leaves a middle-range request to a more general paged digit source.
     */
    static Optional<BigInteger> trySlice(DecimalPower value, BigInteger first, int width, int workBits) {
        if (first.signum() < 0 || width < 0 || workBits < 0) throw new IllegalArgumentException("Invalid binary slice");
        if (width == 0) return Optional.of(ZERO);
        if (width > workBits) return Optional.empty();
        var end = first.add(BigInteger.valueOf(width));
        var modulus = ONE.shiftLeft(width);
        if (value.isOrdinary()) return Optional.of(scaleDown(value.ordinaryValue().abs(), first, false).mod(modulus));

        var terms = value.terms();
        int denominatorTwos = terms.denominator().getLowestSetBit();
        var leadingStart = terms.exponent().add(BigInteger.valueOf(terms.coefficient().getLowestSetBit() - (long) denominatorTwos));
        if (end.compareTo(leadingStart) <= 0) {
            // Below the leading term this integer agrees with offset/denominator in the dyadic residues.
            var offset = terms.offset().shiftRight(denominatorTwos);
            if (value.signum() < 0) offset = offset.negate();
            var odd = terms.denominator().shiftRight(denominatorTwos);
            if (odd.equals(ONE)) return Optional.of(scaleDown(offset, first, false).mod(modulus));
            if (first.compareTo(BigInteger.valueOf(offset.abs().bitLength())) >= 0) {
                return Optional.of(lowRationalSlice(offset, odd, first, modulus));
            }
        }

        var allowance = BigInteger.valueOf(workBits);
        if (end.compareTo(allowance) <= 0) {
            var lowModulus = ONE.shiftLeft(end.intValueExact());
            var residue = value.mod(lowModulus);
            if (value.signum() < 0) residue = residue.negate().mod(lowModulus);
            return Optional.of(residue.shiftRight(first.intValueExact()));
        }
        var remaining = value.bitLength().subtract(first);
        if (remaining.signum() <= 0) return Optional.of(ZERO);
        if (remaining.compareTo(allowance) > 0) return Optional.empty();
        return Optional.of(leadingMagnitude(value, remaining.intValueExact()).bits().mod(modulus));
    }

    /** The discarded suffix solves odd * suffix = offset + carry * 2^first. */
    private static BigInteger lowRationalSlice(BigInteger offset, BigInteger odd, BigInteger first, BigInteger modulus) {
        var inversePower = TWO.modPow(first, odd).modInverse(odd);
        var carry = offset.negate().mod(odd).multiply(inversePower).mod(odd);
        if (carry.signum() == 0 && offset.signum() < 0) carry = odd;
        return carry.negate().mod(modulus).multiply(odd.modInverse(modulus)).mod(modulus);
    }

    /** Compare only the certified information available from both operands. */
    static PrefixOrder compareMagnitude(Head first, Head second) {
        int size = first.bitLength().compareTo(second.bitLength());
        if (size != 0) return size < 0 ? PrefixOrder.LESS : PrefixOrder.GREATER;
        int width = Math.min(first.width(), second.width());
        var left = first.bits().shiftRight(first.width() - width);
        var right = second.bits().shiftRight(second.width() - width);
        int order = left.compareTo(right);
        if (order != 0) return order < 0 ? PrefixOrder.LESS : PrefixOrder.GREATER;
        return first.bitLength().equals(BigInteger.valueOf(width)) ? PrefixOrder.EQUAL : PrefixOrder.UNRESOLVED;
    }

    private static Interval enclose(DecimalPower.Terms t, int precision) {
        var power = powerOfTen(t.exponent(), precision);
        var a = t.coefficient();
        // The compact representation's sign normally matches its leading term. Keep the interval ordered in either case.
        BigInteger lower = (a.signum() > 0 ? power.lower() : power.upper()).multiply(a);
        BigInteger upper = (a.signum() > 0 ? power.upper() : power.lower()).multiply(a);
        lower = lower.add(scaleDown(t.offset(), power.scale(), false));
        upper = upper.add(scaleDown(t.offset(), power.scale(), true));
        var numerator = rounded(new Interval(lower, upper, power.scale()), precision);
        if (t.denominator().equals(ONE)) return numerator;
        // Bring the quotient's mantissa back to the working precision even for a finite large denominator.
        int wanted = Math.addExact(precision, t.denominator().bitLength());
        int extra = Math.max(0, wanted - numerator.upper().abs().bitLength());
        BigInteger lo = floorDivide(numerator.lower().shiftLeft(extra), t.denominator());
        BigInteger hi = floorDivide(numerator.upper().shiftLeft(extra).negate(), t.denominator()).negate();
        return rounded(new Interval(lo, hi, numerator.scale().subtract(BigInteger.valueOf(extra))), precision);
    }

    static Interval powerOfTen(BigInteger exponent, int precision) {
        // Nearby positions share the pure power, even when their affine terms differ.
        // The retention budget never limits computation or precision refinement.
        if (precision > RETAINED_BITS || exponent.bitLength() > RETAINED_BITS) {
            return computePowerOfTen(exponent, precision);
        }
        int hash = 31 * exponent.hashCode() + precision;
        int slot = (hash ^ (hash >>> 8)) & (POWERS.length() - 1);
        var saved = POWERS.get(slot);
        if (saved != null && saved.precision() == precision && saved.exponent().equals(exponent)) {
            return saved.interval();
        }
        // Concurrent misses can duplicate work. Publish the entire immutable entry together.
        var interval = computePowerOfTen(exponent, precision);
        POWERS.set(slot, new Power(exponent, precision, interval));
        return interval;
    }

    private static Interval computePowerOfTen(BigInteger exponent, int precision) {
        var result = Interval.exact(ONE);
        var factor = Interval.exact(TEN);
        for (int bit = 0; bit < exponent.bitLength(); bit++) {
            if (exponent.testBit(bit)) result = multiply(result, factor, precision);
            if (bit + 1 < exponent.bitLength()) factor = multiply(factor, factor, precision);
        }
        return result;
    }

    private static Interval multiply(Interval a, Interval b, int precision) {
        return rounded(new Interval(a.lower().multiply(b.lower()), a.upper().multiply(b.upper()), a.scale().add(b.scale())), precision);
    }

    private static Interval rounded(Interval value, int precision) {
        int discarded = Math.max(value.lower().abs().bitLength(), value.upper().abs().bitLength()) - precision;
        if (discarded <= 0) return value;
        var cut = BigInteger.valueOf(discarded);
        return new Interval(scaleDown(value.lower(), cut, false), scaleDown(value.upper(), cut, true), value.scale().add(cut));
    }

    /** Compute an integer bound for value / 2^scale without allocating a huge zero or sign span. */
    private static BigInteger scaleDown(BigInteger value, BigInteger scale, boolean roundUp) {
        if (value.signum() == 0) return ZERO;
        if (scale.signum() < 0) return value.shiftLeft(scale.negate().intValueExact());
        if (scale.compareTo(BigInteger.valueOf(value.abs().bitLength())) >= 0) {
            if (roundUp) return value.signum() > 0 ? ONE : ZERO;
            return value.signum() < 0 ? ONE.negate() : ZERO;
        }
        int bits = scale.intValueExact();
        var floor = value.shiftRight(bits);
        return roundUp && value.getLowestSetBit() < bits ? floor.add(ONE) : floor;
    }

    private static BigInteger floorDivide(BigInteger numerator, BigInteger denominator) {
        var qr = numerator.divideAndRemainder(denominator);
        return qr[1].signum() < 0 ? qr[0].subtract(ONE) : qr[0];
    }

    private static BigInteger valuationTwo(DecimalPower.Terms value) {
        int coefficientTwos = value.coefficient().getLowestSetBit();
        var leadingTwos = value.exponent().add(BigInteger.valueOf(coefficientTwos));
        BigInteger numeratorTwos = leadingTwos;
        if (value.offset().signum() != 0) {
            int offsetTwos = value.offset().getLowestSetBit();
            var localTwos = BigInteger.valueOf(offsetTwos);
            numeratorTwos = leadingTwos.min(localTwos);
            if (leadingTwos.equals(localTwos)) {
                // The exponent here is bounded by the trailing zeros of an already allocated finite offset.
                var leadingOdd = value.coefficient().shiftRight(coefficientTwos)
                        .multiply(FIVE.pow(value.exponent().intValueExact()));
                var oddSum = leadingOdd.add(value.offset().shiftRight(offsetTwos));
                numeratorTwos = numeratorTwos.add(BigInteger.valueOf(oddSum.getLowestSetBit()));
            }
        }
        return numeratorTwos.subtract(BigInteger.valueOf(value.denominator().getLowestSetBit()));
    }
}
