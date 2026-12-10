package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Compares squared distances using sparse sums of powers of ten and exact denominators. */
final class SparseDecimalDistance implements Comparable<SparseDecimalDistance> {
    private final Ratio squared;

    private SparseDecimalDistance(Ratio squared) { this.squared = squared; }

    record Point(Ratio x, Ratio y, Ratio z) {
        static Point of(GameplayPosition position) {
            var x = Ratio.coordinate(position.x().absoluteBlock(), position.x().fraction());
            var y = Ratio.coordinate(position.y().absoluteBlock(), position.y().fraction());
            var z = Ratio.coordinate(position.z().absoluteBlock(), position.z().fraction());
            return x == null || y == null || z == null ? null : new Point(x, y, z);
        }

        SparseDecimalDistance squaredDistanceTo(Point other) {
            if (other == null) return null;
            return new SparseDecimalDistance(x.subtract(other.x).square().add(y.subtract(other.y).square())
                    .add(z.subtract(other.z).square()));
        }
    }

    @Override public int compareTo(SparseDecimalDistance other) {
        return squared.subtract(other.squared).numerator.signum();
    }

    private record Ratio(Powers numerator, Powers denominator) {
        static Ratio coordinate(ExactInteger block, ExactDecimal fraction) {
            var whole = whole(block);
            if (whole == null || fraction.signum() == 0) return whole;
            var part = fraction(fraction);
            return part == null ? null : whole.add(part);
        }

        private static Ratio whole(ExactInteger integer) {
            var decimal = integer.asDecimal();
            if (decimal == null) return null;
            var affine = decimal.terms();
            var powers = new TreeMap<ExactInteger, BigInteger>();
            Powers.put(powers, ExactInteger.of(affine.exponent()), affine.coefficient());
            Powers.put(powers, ExactInteger.ZERO, affine.offset());
            return new Ratio(new Powers(powers), Powers.constant(affine.denominator()));
        }

        private static Ratio fraction(ExactDecimal fraction) {
            var explicit = fraction.explicitRatio();
            if (explicit != null) {
                var top = whole(explicit.numerator());
                var bottom = whole(explicit.denominator());
                return top == null || bottom == null ? null : new Ratio(top.numerator.multiply(bottom.denominator),
                        top.denominator.multiply(bottom.numerator));
            }

            // The inclusive start and exclusive end of each run encode its finite geometric series.
            var powers = new TreeMap<ExactInteger, BigInteger>();
            for (var run : fraction.digitRuns()) {
                var digit = BigInteger.valueOf(run.digit());
                Powers.put(powers, ExactInteger.ONE.subtract(run.start()), digit);
                Powers.put(powers, ExactInteger.ONE.subtract(run.end()), digit.negate());
            }
            return new Ratio(new Powers(powers), Powers.constant(BigInteger.valueOf(9)));
        }

        Ratio add(Ratio other) { return combine(other, false); }
        Ratio subtract(Ratio other) { return combine(other, true); }

        private Ratio combine(Ratio other, boolean subtract) {
            if (denominator.equals(other.denominator))
                return new Ratio(numerator.combine(other.numerator, subtract), denominator);
            var left = numerator.multiply(other.denominator);
            var right = other.numerator.multiply(denominator);
            return new Ratio(left.combine(right, subtract), denominator.multiply(other.denominator));
        }

        Ratio square() { return new Ratio(numerator.multiply(numerator), denominator.multiply(denominator)); }
    }

    private record Powers(NavigableMap<ExactInteger, BigInteger> terms) {
        static Powers constant(BigInteger value) {
            var powers = new TreeMap<ExactInteger, BigInteger>();
            put(powers, ExactInteger.ZERO, value);
            return new Powers(powers);
        }

        static void put(NavigableMap<ExactInteger, BigInteger> powers, ExactInteger exponent, BigInteger coefficient) {
            if (coefficient.signum() == 0) return;
            powers.merge(exponent, coefficient, (old, added) -> {
                var sum = old.add(added);
                return sum.signum() == 0 ? null : sum;
            });
        }

        Powers combine(Powers other, boolean subtract) {
            var powers = new TreeMap<>(terms);
            other.terms.forEach((exponent, coefficient) -> put(powers, exponent, subtract ? coefficient.negate() : coefficient));
            return new Powers(powers);
        }

        Powers multiply(Powers other) {
            var powers = new TreeMap<ExactInteger, BigInteger>();
            terms.forEach((left, a) -> other.terms.forEach((right, b) -> put(powers, left.add(right), a.multiply(b))));
            return new Powers(powers);
        }

        int signum() {
            var remaining = BigInteger.ZERO;
            for (var coefficient : terms.values()) remaining = remaining.add(coefficient.abs());
            var prefix = BigInteger.ZERO;
            ExactInteger previous = null;
            for (var term : terms.descendingMap().entrySet()) {
                var exponent = term.getKey();
                var coefficient = term.getValue();
                if (prefix.signum() != 0) {
                    // Since 10^gap >= 2^(3*gap), a large gap makes the nonzero prefix outweigh every remaining term.
                    int decisiveGap = (int)((remaining.bitLength() + 2L) / 3);
                    if (previous.compareTo(exponent.add(ExactInteger.of(decisiveGap))) >= 0) return prefix.signum();
                    int gap = previous.boundedDifference(exponent, 0, decisiveGap - 1);
                    prefix = prefix.multiply(BigInteger.TEN.pow(gap));
                }
                prefix = prefix.add(coefficient);
                remaining = remaining.subtract(coefficient.abs());
                previous = exponent;
            }
            return prefix.signum();
        }
    }
}
