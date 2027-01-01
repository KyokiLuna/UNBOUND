package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static java.math.BigInteger.ONE;
import static java.math.BigInteger.TWO;
import static java.math.BigInteger.ZERO;

/**
 * Numerical phases for explicit remainder queries. A result identifies neither an
 * absolute cell nor a persistent key. See docs/phase5-coordinate-alignment.md.
 * All caches and work accounting belong to a single query.
 */
final class GridResidues {
    // Keep the existing ArithmeticException boundary for commands and coordinate
    // decoding. A refusal says nothing about the mathematical validity of the input.
    static final class Unsupported extends ArithmeticException {
        Unsupported(String detail) { super(detail); }
    }

    static final class Exhausted extends ArithmeticException {
        Exhausted(String detail) { super(detail); }
    }

    private static final BigInteger THREE = BigInteger.valueOf(3);
    private static final BigInteger TREE_GRID = BigInteger.valueOf(3L << 20);
    private static final BigInteger TREE_PHASE = BigInteger.valueOf((1L << 20) - 1);
    private static final BigInteger COMMON_HEIGHT_FLOOR = THREE.pow(27);
    private static final int WORK = 262144;
    private final Map<BigInteger, BigInteger> periods = new HashMap<>();
    private final Map<BigInteger, BigInteger> treePhases = new HashMap<>();
    private int remaining = WORK;

    private void spend(int units) {
        if (units > remaining) throw new Exhausted("Unresolved grid residue: work budget exhausted");
        remaining -= units;
    }

    BigInteger width(ExactInteger value) {
        if (value.isNamed()) throw new Unsupported("Expected a positive numerical grid width");
        if (value.signum() <= 0)
            throw new ArithmeticException("Expected a positive numerical grid width");
        // Only a modulus is materialized. Decline work before expanding a sparse width.
        if (value.bitLength().compareTo(BigInteger.valueOf(remaining)) > 0)
            throw new Exhausted("Unresolved grid residue: modulus exceeds working memory budget");
        var m = value.toBigIntegerExact();
        spend(m.bitLength());
        return m;
    }

    /** The unscaled named anchor is 4*b(i)-1. The replayed lower bound exceeds
     * every reduction depth admitted by this job. No digit of i is assumed. */
    BigInteger tree(BigInteger m) {
        return treePhases.computeIfAbsent(m, width -> {
            // Only the actual (possibly lifted) modulus can use this certified phase.
            if (width.signum() > 0 && width.bitLength() <= TREE_GRID.bitLength()
                    && TREE_GRID.mod(width).signum() == 0) {
                // Memoize and charge the original period chain. Other terms in this
                // same query can reuse it, and the refusal boundary stays fixed.
                var next = width;
                while (!next.equals(ONE)) next = period(next);
                return TREE_PHASE.mod(width);
            }
            return stableTower(TWO, width).shiftLeft(2).subtract(ONE).mod(width);
        });
    }

    // G1 = 3 ↑↑↑↑ 3. Every Gk, k >= 1, is a tower of threes of height
    // at least 3 ↑↑ 3 = 3^27. This bound also suffices for 3 ↑↑↑ 3.
    BigInteger graham(BigInteger m) {
        return stableTower(THREE, m);
    }

    private BigInteger stableTower(BigInteger base, BigInteger m) {
        // At most WORK reductions. The remaining height must still force the
        // capped exponent to reach its threshold even for the smallest base.
        if (COMMON_HEIGHT_FLOOR.subtract(BigInteger.valueOf(WORK)).compareTo(BigInteger.valueOf(m.bitLength())) < 0)
            throw new Unsupported("Unproven tower stabilization at requested width");
        return tower(ExactInteger.of(base), ExactInteger.of(COMMON_HEIGHT_FLOOR), m);
    }

    /** Height zero is one. Track the actual small exponent separately until
     * it is large enough that all non-unit prime-power factors vanish. */
    BigInteger tower(ExactInteger base, ExactInteger height, BigInteger m) {
        if (base.isNamed() || height.isNamed()) throw new Unsupported("Expected a positive tower base and nonnegative numerical height");
        if (base.signum() <= 0 || height.signum() < 0)
            throw new ArithmeticException("Expected a positive tower base and nonnegative numerical height");
        if (base.equals(ExactInteger.ONE)) return ONE.mod(m);
        var chain = new ArrayList<BigInteger>();
        var width = m;
        while (!width.equals(ONE) && height.compareTo(BigInteger.valueOf(chain.size())) > 0) {
            chain.add(width);
            width = period(width);
        }
        int threshold = m.bitLength();
        int small = 1;
        // A remaining height can be enormous, but the capped value reaches
        // the threshold after only a few steps for every base >= 2.
        for (int i = 0; small < threshold && height.compareTo(BigInteger.valueOf(chain.size() + i)) > 0; i++)
            small = cappedPower(base, small, threshold);
        var result = ONE.mod(width); // height zero, or modulus one
        for (int i = chain.size() - 1; i >= 0; i--) {
            var next = chain.get(i);
            var reduced = base.mod(next).toBigIntegerExact();
            result = reduced.modPow(lifted(reduced, next, result, width, small, threshold), next);
            small = cappedPower(base, small, threshold);
            width = next;
        }
        return result;
    }

    private static int cappedPower(ExactInteger base, int exponent, int threshold) {
        if (base.compareTo(BigInteger.valueOf(threshold)) >= 0) return threshold;
        int factor = base.intValueExact();
        int result = 1;
        for (int i = 0; i < exponent; i++) {
            if (result > (threshold - 1) / factor) return threshold;
            result *= factor;
        }
        return result;
    }

    BigInteger power(BigInteger base, ExactInteger exponent, BigInteger m) {
        if (exponent.isNamed()) throw new Unsupported("Expected a nonnegative numerical exponent");
        if (exponent.signum() < 0)
            throw new ArithmeticException("Expected a nonnegative numerical exponent");
        if (exponent.isDense()) return base.modPow(exponent.toBigIntegerExact(), m);
        var period = period(m);
        int threshold = m.bitLength();
        int small = exponent.compareTo(BigInteger.valueOf(threshold)) < 0 ? exponent.intValueExact() : threshold;
        return base.modPow(lifted(base, m, exponent.mod(period).toBigIntegerExact(), period, small, threshold), m);
    }

    private static BigInteger lifted(BigInteger base, BigInteger m, BigInteger residue, BigInteger period,
                                     int small, int threshold) {
        if (small < threshold) return BigInteger.valueOf(small);
        // Direct certificate: equality at this threshold persists after multiplying
        // by any further power of the same base. No coprimality assumption.
        var start = BigInteger.valueOf(threshold);
        if (!base.modPow(start, m).equals(base.modPow(start.add(period), m)))
            throw new Unsupported("Unresolved grid residue: power period failed verification");
        return residue.add(period.multiply(start));
    }

    // Exact Euler totient by removing entire prime powers in increasing order.
    // Never assume the unfactored cofactor is prime after a work refusal.
    private BigInteger period(BigInteger m) {
        var known = periods.get(m);
        if (known != null) return known;
        spend(m.bitLength());
        var n = m.shiftRight(m.getLowestSetBit());
        var phi = m.testBit(0) ? m : m.shiftRight(1);
        for (var p = THREE; p.multiply(p).compareTo(n) <= 0; p = p.add(TWO)) {
            spend(1 + n.bitLength() / 64);
            if (n.mod(p).signum() != 0) continue;
            phi = phi.subtract(phi.divide(p));
            do {
                spend(1 + n.bitLength() / 64);
                n = n.divide(p);
            } while (n.mod(p).signum() == 0);
        }
        if (!n.equals(ONE)) phi = phi.subtract(phi.divide(n));
        periods.put(m, phi);
        return phi;
    }

    BigInteger factorial(ExactInteger n, BigInteger m) {
        if (n.isNamed()) throw new Unsupported("Expected a nonnegative factorial argument");
        if (n.signum() < 0) throw new ArithmeticException("Expected a nonnegative factorial argument");
        if (n.compareTo(m) >= 0 || m.equals(ONE)) return ZERO;
        var result = ONE;
        for (int i = 2; n.compareTo(BigInteger.valueOf(i)) >= 0; i++) {
            spend(1 + result.bitLength() / 64);
            result = result.multiply(BigInteger.valueOf(i)).mod(m);
            if (result.signum() == 0) break;
        }
        return result;
    }

    record Parts(BigInteger block, BigInteger numerator) { }

    /** Floor and residual within a numerical cell for an existing affine chart spelling. */
    Parts phase(TreeAddress address, BigInteger width) {
        var d = width(address.denominator());
        var lifted = width.multiply(d);
        var product = address.numerator().mod(lifted).toBigIntegerExact().multiply(tree(lifted)).mod(lifted);
        var parts = product.divideAndRemainder(d);
        var block = parts[0].add(address.offset().mod(width).toBigIntegerExact()).mod(width);
        return new Parts(block, parts[1]);
    }
}
