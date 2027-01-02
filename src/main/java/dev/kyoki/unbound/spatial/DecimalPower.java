package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static java.math.BigInteger.ONE;
import static java.math.BigInteger.TEN;
import static java.math.BigInteger.ZERO;

/** A compact exact integer of the form (coefficient * 10^exponent + offset) / denominator. */
final class DecimalPower implements Comparable<DecimalPower> {
    private static final BigInteger FIVE = BigInteger.valueOf(5);
    private static final BigInteger INLINE_EXPONENT = BigInteger.valueOf(96);
    private static final BigInteger HASH_MODULUS = ONE.shiftLeft(32);
    private static final int RESIDUE_CACHE_ENTRIES = 32;
    private static final Map<ModularKey, BigInteger> ODD_RESIDUES = new LinkedHashMap<>(32, .75f, true);

    /** Reduced affine terms. Numeric equality also covers materialized ordinary values. */
    record Terms(BigInteger coefficient, BigInteger exponent, BigInteger offset, BigInteger denominator) { }
    record DivMod(DecimalPower quotient, BigInteger remainder) { }
    private record ModularKey(BigInteger exponent, BigInteger oddModulus) { }

    private final Terms terms;
    private volatile BigInteger bitLength;

    private DecimalPower(Terms terms) {
        this.terms = terms;
    }

    Terms terms() {
        return terms;
    }

    boolean isOrdinary() {
        return terms.coefficient().signum() == 0;
    }

    BigInteger ordinaryValue() {
        if (!isOrdinary()) throw new ArithmeticException("Use the compact decimal power terms");
        return terms.offset();
    }

    static DecimalPower ordinary(BigInteger value) {
        return new DecimalPower(new Terms(ZERO, ZERO, requireOrdinary(value), ONE));
    }

    static DecimalPower powerOfTen(BigInteger exponent) {
        return of(ONE, exponent, ZERO, ONE);
    }

    static DecimalPower of(BigInteger coefficient, BigInteger exponent, BigInteger offset, BigInteger denominator) {
        return normalize(requireOrdinary(coefficient), requireOrdinary(exponent), requireOrdinary(offset),
                requireOrdinary(denominator), true);
    }

    private static BigInteger requireOrdinary(BigInteger value) {
        if (Objects.requireNonNull(value).getClass() != BigInteger.class) {
            throw new IllegalArgumentException("Expected an immutable native integer");
        }
        return value;
    }

    private static DecimalPower normalize(BigInteger coefficient, BigInteger exponent, BigInteger offset,
                                          BigInteger denominator, boolean checkInteger) {
        if (exponent.signum() < 0 || denominator.signum() == 0) {
            throw new ArithmeticException("Expected a nonnegative exponent and a nonzero denominator");
        }
        if (denominator.signum() < 0) {
            coefficient = coefficient.negate();
            offset = offset.negate();
            denominator = denominator.negate();
        }
        if (coefficient.signum() == 0 || exponent.signum() == 0) return ordinary(exactDivide(coefficient.add(offset), denominator));

        // Move the common base-ten valuation of the reduced leading coefficient into the exponent.
        // Compute the shift using only coefficients already present in memory.
        BigInteger coefficientGcd = coefficient.abs().gcd(denominator);
        BigInteger numerator = coefficient.abs().divide(coefficientGcd);
        BigInteger divisor = denominator.divide(coefficientGcd);
        int twos = numerator.getLowestSetBit() - divisor.getLowestSetBit();
        int shift;
        if (divisor.mod(FIVE).signum() == 0) shift = Math.min(twos, -fives(divisor, Integer.MAX_VALUE));
        else shift = twos <= 0 ? twos : fives(numerator, twos);
        if (shift < 0) shift = exponent.min(BigInteger.valueOf(-(long) shift)).negate().intValueExact();
        if (shift > 0) coefficient = coefficient.divide(TEN.pow(shift));
        if (shift < 0) coefficient = coefficient.multiply(TEN.pow(-shift));
        exponent = exponent.add(BigInteger.valueOf(shift));

        BigInteger common = coefficient.abs().gcd(offset.abs()).gcd(denominator);
        if (!common.equals(ONE)) {
            coefficient = coefficient.divide(common);
            offset = offset.divide(common);
            denominator = denominator.divide(common);
        }
        return finish(new Terms(coefficient, exponent, offset, denominator), checkInteger);
    }

    private static DecimalPower finish(Terms terms, boolean checkInteger) {
        var exponent = terms.exponent();
        // When the finite coefficients are already as wide as the gap, folding allocates work
        // proportional to those inputs. A genuinely wide isolated power always stays compact.
        int width = finiteWidth(terms);
        var foldUpTo = INLINE_EXPONENT.max(BigInteger.valueOf(2L * (width + 1L)));
        // BigInteger is an optional native adapter for this operation. Retain the exact terms if it cannot hold the product.
        if (exponent.compareTo(foldUpTo) <= 0
                && exponent.compareTo(BigInteger.valueOf((Integer.MAX_VALUE - 2L - width) / 4)) <= 0) {
            return ordinary(exactDivide(terms.coefficient().multiply(TEN.pow(exponent.intValueExact())).add(terms.offset()),
                    terms.denominator()));
        }
        if (checkInteger && !terms.denominator().equals(ONE)
                && numeratorMod(terms.coefficient(), exponent, terms.offset(), terms.denominator()).signum() != 0) {
            throw new ArithmeticException("The affine decimal power must denote an integer");
        }
        return new DecimalPower(terms);
    }

    /** Exact conversion for a consumer requesting the expanded value. Bound the
     * numerator before allocating it, including the carry from the signed offset.
     * 10^e <= 2^(4e), so width + 4e + 1 bits suffice even before division. */
    Optional<BigInteger> tryMaterialize(int workBits) {
        long spare = (long)workBits - finiteWidth(terms) - 1;
        if (spare < 0 || terms.exponent().compareTo(BigInteger.valueOf(spare / 4)) > 0)
            return Optional.empty();
        var power = TEN.pow(terms.exponent().intValueExact());
        var numerator = terms.coefficient().multiply(power).add(terms.offset());
        return Optional.of(exactDivide(numerator, terms.denominator()));
    }

    private static int finiteWidth(Terms terms) {
        return Math.max(terms.denominator().bitLength(),
                Math.max(terms.offset().abs().bitLength(), terms.coefficient().abs().bitLength()));
    }

    // The low common valuation only matters up to the size of the ordinary coefficient.
    private static int fives(BigInteger number, int limit) {
        int count = 0;
        while (count < limit && !number.equals(ONE)) {
            BigInteger[] divided = number.divideAndRemainder(FIVE);
            if (divided[1].signum() != 0) break;
            number = divided[0];
            count++;
        }
        return count;
    }

    private static BigInteger exactDivide(BigInteger numerator, BigInteger denominator) {
        BigInteger[] result = numerator.divideAndRemainder(denominator);
        if (result[1].signum() != 0) throw new ArithmeticException("Expected an integer quotient");
        return result[0];
    }

    DecimalPower add(BigInteger ordinaryOffset) {
        if (ordinaryOffset.signum() == 0) return this;
        var offset = terms.offset().add(terms.denominator().multiply(ordinaryOffset));
        if (terms.coefficient().signum() == 0) return ordinary(offset);
        // Adding a multiple of the denominator preserves the reduced common divisor and integrality.
        return finish(new Terms(terms.coefficient(), terms.exponent(), offset, terms.denominator()), false);
    }

    DecimalPower subtract(BigInteger ordinaryOffset) {
        return add(ordinaryOffset.negate());
    }

    DecimalPower negate() {
        if (isOrdinary()) return ordinary(terms.offset().negate());
        return new DecimalPower(new Terms(terms.coefficient().negate(), terms.exponent(), terms.offset().negate(), terms.denominator()));
    }

    /** Combine terms when their alignment is small relative to the finite coefficients. */
    Optional<DecimalPower> tryAdd(DecimalPower other) {
        if (isOrdinary()) return Optional.of(other.add(ordinaryValue()));
        if (other.isOrdinary()) return Optional.of(add(other.ordinaryValue()));
        if (terms.exponent().compareTo(other.terms.exponent()) < 0) return other.tryAdd(this);
        var high = terms;
        var low = other.terms;
        var gap = high.exponent().subtract(low.exponent());
        long width = Math.max(finiteWidth(high), finiteWidth(low));
        if (!canAlign(gap, width)) return Optional.empty();
        var coefficient = high.coefficient().multiply(low.denominator()).multiply(TEN.pow(gap.intValueExact()))
                .add(low.coefficient().multiply(high.denominator()));
        var offset = high.offset().multiply(low.denominator()).add(low.offset().multiply(high.denominator()));
        return Optional.of(normalize(coefficient, low.exponent(), offset, high.denominator().multiply(low.denominator()), false));
    }

    /** An empty result requires a representation with more than one widely separated power. */
    Optional<DecimalPower> tryMultiply(DecimalPower other) {
        if (isOrdinary()) return Optional.of(other.scale(ordinaryValue()));
        if (other.isOrdinary()) return Optional.of(scale(other.ordinaryValue()));
        var right = other.terms;
        var lowestExponent = terms.exponent();
        var exponent = lowestExponent.add(right.exponent());
        var coefficient = terms.coefficient().multiply(right.coefficient());
        var leftCross = terms.coefficient().multiply(right.offset());
        var rightCross = right.coefficient().multiply(terms.offset());
        if (lowestExponent.equals(right.exponent())) {
            leftCross = leftCross.add(rightCross);
            rightCross = ZERO;
        }
        var offset = terms.offset().multiply(right.offset());
        var denominator = terms.denominator().multiply(right.denominator());
        if (leftCross.signum() == 0 && rightCross.signum() == 0) {
            return Optional.of(normalize(coefficient, exponent, offset, denominator, false));
        }
        if (leftCross.signum() == 0) lowestExponent = right.exponent();
        else if (rightCross.signum() != 0) lowestExponent = lowestExponent.min(right.exponent());
        var gap = exponent.subtract(lowestExponent);
        long width = Math.max(finiteWidth(terms), finiteWidth(right));
        if (!canAlign(gap, width)) return Optional.empty();
        coefficient = coefficient.multiply(TEN.pow(gap.intValueExact()));
        if (leftCross.signum() != 0) coefficient = coefficient.add(monomialAt(leftCross, terms.exponent(), lowestExponent));
        if (rightCross.signum() != 0) coefficient = coefficient.add(monomialAt(rightCross, right.exponent(), lowestExponent));
        return Optional.of(normalize(coefficient, lowestExponent, offset, denominator, false));
    }

    private static BigInteger monomialAt(BigInteger coefficient, BigInteger exponent, BigInteger base) {
        return coefficient.multiply(TEN.pow(exponent.subtract(base).intValueExact()));
    }

    private static boolean canAlign(BigInteger gap, long width) {
        if (gap.signum() == 0) return true;
        var alignment = INLINE_EXPONENT.max(BigInteger.valueOf(width));
        var nativeAlignment = BigInteger.valueOf((Integer.MAX_VALUE - 2L - 2 * width) / 4);
        return gap.compareTo(alignment.min(nativeAlignment)) <= 0;
    }

    // Only allocated by compact binary splits or joins. No coordinate keys.
    private static final class GridPowers {
        private static final BigInteger[] FIVES = new BigInteger[Integer.SIZE - 1];
        static {
            FIVES[0] = ONE;
            for (int i = 1; i < FIVES.length; i++) FIVES[i] = FIVES[i - 1].multiply(FIVE);
        }
    }

    // Positive power-of-two grid widths fitting an int. Require enough
    // decimal places for the leading power to absorb the entire shift.
    // Other widths and denominators keep the general affine operations.
    private int binaryGridShift(BigInteger width) {
        if (isOrdinary() || !terms.denominator().equals(ONE) || width.signum() <= 0
                || width.bitLength() >= Integer.SIZE) return 0;
        int shift = width.getLowestSetBit();
        return shift == width.bitLength() - 1 && terms.exponent().compareTo(BigInteger.valueOf(shift)) > 0
                ? shift : 0;
    }

    DecimalPower scale(BigInteger factor) {
        if (factor.equals(ONE)) return this;
        int shift = binaryGridShift(factor);
        if (shift > 0) {
            // Match each introduced two with a five already in the normalized
            // coefficient. The common grid inverse cancels all of them at once.
            var coefficient = terms.coefficient();
            int digits = 0;
            if (coefficient.testBit(0)) {
                var qr = coefficient.divideAndRemainder(GridPowers.FIVES[shift]);
                if (qr[1].signum() == 0) {
                    coefficient = qr[0];
                    digits = shift;
                } else {
                    digits = fives(coefficient.abs(), shift);
                    if (digits > 0) coefficient = coefficient.divide(GridPowers.FIVES[digits]);
                }
            }
            return finish(new Terms(coefficient.shiftLeft(shift - digits),
                    terms.exponent().add(BigInteger.valueOf(digits)), terms.offset().shiftLeft(shift), ONE), false);
        }
        return normalize(terms.coefficient().multiply(factor), terms.exponent(), terms.offset().multiply(factor),
                terms.denominator(), false);
    }

    /** Euclidean remainder with a positive finite divisor. Does not allocate the quotient. */
    BigInteger mod(BigInteger positiveDivisor) {
        if (positiveDivisor.signum() <= 0) throw new ArithmeticException("Expected a positive divisor");
        if (terms.coefficient().signum() == 0) return terms.offset().mod(positiveDivisor);
        BigInteger modulus = terms.denominator().multiply(positiveDivisor);
        return numeratorMod(terms.coefficient(), terms.exponent(), terms.offset(), modulus).divide(terms.denominator());
    }

    DivMod floorDivMod(BigInteger positiveDivisor) {
        int shift = binaryGridShift(positiveDivisor);
        if (shift > 0) {
            // Only the signed offset contributes a remainder. Cancel leading
            // twos, then trade each remaining divisor two for 5 / 10.
            var coefficient = terms.coefficient();
            int twos = Math.min(shift, coefficient.getLowestSetBit());
            int digits = shift - twos;
            coefficient = coefficient.shiftRight(twos);
            if (digits > 0) coefficient = coefficient.multiply(GridPowers.FIVES[digits]);
            var quotient = finish(new Terms(coefficient, terms.exponent().subtract(BigInteger.valueOf(digits)),
                    terms.offset().shiftRight(shift), ONE), false);
            return new DivMod(quotient, terms.offset().and(positiveDivisor.subtract(ONE)));
        }
        BigInteger remainder = mod(positiveDivisor);
        if (positiveDivisor.equals(ONE)) return new DivMod(this, remainder);
        var quotient = normalize(terms.coefficient(), terms.exponent(), terms.offset().subtract(remainder.multiply(terms.denominator())),
                terms.denominator().multiply(positiveDivisor), false);
        return new DivMod(quotient, remainder);
    }

    /** Truncating quotient and dividend-signed remainder, as in BigInteger. */
    DivMod divideAndRemainder(BigInteger divisor) {
        var positive = divisor.abs();
        var pair = floorDivMod(positive);
        var quotient = pair.quotient();
        var remainder = pair.remainder();
        if (signum() < 0 && remainder.signum() != 0) {
            quotient = quotient.add(ONE);
            remainder = remainder.subtract(positive);
        }
        return new DivMod(divisor.signum() < 0 ? quotient.negate() : quotient, remainder);
    }

    BigInteger remainder(BigInteger divisor) {
        var positive = divisor.abs();
        var remainder = mod(positive);
        return signum() < 0 && remainder.signum() != 0 ? remainder.subtract(positive) : remainder;
    }

    BigInteger bitLength() {
        var length = bitLength;
        if (length == null) {
            length = DecimalPowerBinary.leadingMagnitude(this, 0).bitLength();
            bitLength = length;
        }
        return length;
    }

    BigInteger lowestSetBit() {
        return DecimalPowerBinary.lowestSetBit(this);
    }

    Optional<BigInteger> tryBitSlice(BigInteger first, int width, int workBits) {
        return DecimalPowerBinary.trySlice(this, first, width, workBits);
    }

    int lowWord() {
        // An unsigned residue is deliberately reduced to its two's complement word.
        return (int)mod(HASH_MODULUS).longValueExact();
    }

    private static BigInteger numeratorMod(BigInteger coefficient, BigInteger exponent, BigInteger offset, BigInteger modulus) {
        if (modulus.equals(ONE)) return ZERO;
        return coefficient.mod(modulus).multiply(powerResidue(exponent, modulus)).add(offset.mod(modulus)).mod(modulus);
    }

    private static BigInteger powerResidue(BigInteger exponent, BigInteger modulus) {
        int dyadicBits = modulus.getLowestSetBit();
        BigInteger odd = modulus.shiftRight(dyadicBits);
        boolean zeroDyadicResidue = exponent.compareTo(BigInteger.valueOf(dyadicBits)) >= 0;
        if (odd.equals(ONE) && zeroDyadicResidue) return ZERO;
        if (dyadicBits == 0) return oddResidue(exponent, odd);

        BigInteger dyadic = ONE.shiftLeft(dyadicBits);
        BigInteger low = zeroDyadicResidue ? ZERO : TEN.modPow(exponent, dyadic);
        if (odd.equals(ONE)) return low;
        BigInteger high = oddResidue(exponent, odd);
        // Recombine the two modular results without a giant modulus exponentiation.
        BigInteger multiplier = high.subtract(low).mod(odd).multiply(dyadic.mod(odd).modInverse(odd)).mod(odd);
        return low.add(multiplier.shiftLeft(dyadicBits));
    }

    private static BigInteger oddResidue(BigInteger exponent, BigInteger odd) {
        // Only bounded ordinary modular work is retained. Larger operands still compute exactly.
        if (odd.bitLength() > 256 || exponent.bitLength() > 4096) return TEN.modPow(exponent, odd);
        var key = new ModularKey(exponent, odd);
        synchronized (ODD_RESIDUES) {
            BigInteger hit = ODD_RESIDUES.get(key);
            if (hit != null) return hit;
        }
        BigInteger computed = TEN.modPow(exponent, odd);
        synchronized (ODD_RESIDUES) {
            BigInteger hit = ODD_RESIDUES.get(key);
            if (hit != null) return hit;
            ODD_RESIDUES.put(key, computed);
            if (ODD_RESIDUES.size() > RESIDUE_CACHE_ENTRIES) ODD_RESIDUES.remove(ODD_RESIDUES.keySet().iterator().next());
        }
        return computed;
    }

    DecimalPower sqrtExact() {
        if (terms.coefficient().signum() == 0) {
            var pair = terms.offset().sqrtAndRemainder();
            if (pair[1].signum() != 0) throw new ArithmeticException("The integer has no exact square root");
            return ordinary(pair[0]);
        }
        if (signum() < 0) throw new ArithmeticException("Square root of negative integer");
        if (terms.offset().signum() != 0) throw new UnsupportedOperationException("Compact square root requires a zero offset");
        // Keep the even part of the exponent symbolic. A reduced positive rational is a square
        // exactly when its numerator and denominator are both squares.
        var exponent = terms.exponent();
        var numerator = exponent.testBit(0) ? terms.coefficient().multiply(TEN) : terms.coefficient();
        var denominator = terms.denominator();
        var common = numerator.gcd(denominator);
        var rootNumerator = numerator.divide(common).sqrtAndRemainder();
        var rootDenominator = denominator.divide(common).sqrtAndRemainder();
        if (rootNumerator[1].signum() != 0 || rootDenominator[1].signum() != 0) {
            throw new ArithmeticException("The integer has no exact square root");
        }
        return normalize(rootNumerator[0], exponent.shiftRight(1), ZERO, rootDenominator[0], false);
    }

    int signum() {
        return signAffine(terms.coefficient(), terms.exponent(), terms.offset());
    }

    @Override public int compareTo(DecimalPower other) {
        if (this == other) return 0;
        var first = terms;
        var second = other.terms;
        if (first.exponent().compareTo(second.exponent()) < 0) return -other.compareTo(this);
        var high = first.coefficient().multiply(second.denominator());
        var low = second.coefficient().multiply(first.denominator()).negate();
        var tail = first.offset().multiply(second.denominator()).subtract(second.offset().multiply(first.denominator()));
        if (high.signum() == 0) return signAffine(low, second.exponent(), tail);
        if (low.signum() == 0) return signAffine(high, first.exponent(), tail);
        var gap = first.exponent().subtract(second.exponent());
        if (gap.signum() == 0) return signAffine(high.add(low), second.exponent(), tail);
        long remainingBits = 1L + Math.max(low.abs().bitLength(), tail.abs().bitLength());
        if (dominates(gap, remainingBits - (high.abs().bitLength() - 1L))) return high.signum();
        // If the comparison needs alignment, the decimal exponent is bounded by the existing finite terms.
        return signAffine(high.multiply(TEN.pow(gap.intValueExact())).add(low), second.exponent(), tail);
    }

    private static int signAffine(BigInteger coefficient, BigInteger exponent, BigInteger tail) {
        int sign = coefficient.signum();
        if (sign == 0) return tail.signum();
        if (tail.signum() == 0 || tail.signum() == sign
                || dominates(exponent, tail.abs().bitLength() - (coefficient.abs().bitLength() - 1L))) return sign;
        return coefficient.multiply(TEN.pow(exponent.intValueExact())).add(tail).signum();
    }

    private static boolean dominates(BigInteger exponent, long existingBits) {
        // If 3*exponent >= existingBits, 10^exponent >= 2^existingBits, strictly larger than any such tail.
        return exponent.compareTo(BigInteger.valueOf((existingBits + 2) / 3)) >= 0;
    }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof DecimalPower value && compareTo(value) == 0;
    }

    @Override public int hashCode() {
        // A numeric hash agrees with comparison even across compact and materialized forms.
        return lowWord();
    }

    @Override public String toString() {
        if (terms.coefficient().signum() == 0) return terms.offset().toString();
        String numerator = terms.coefficient() + "*10^(" + terms.exponent() + ")";
        if (terms.offset().signum() != 0) numerator += (terms.offset().signum() > 0 ? "+" : "") + terms.offset();
        return terms.denominator().equals(ONE) ? numerator : "(" + numerator + ")/" + terms.denominator();
    }
}
