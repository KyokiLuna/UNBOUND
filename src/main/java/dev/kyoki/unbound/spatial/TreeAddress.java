package dev.kyoki.unbound.spatial;

/** Affine address in a named TREE(3) chart. The chart's grid is aligned at its origin. */
record TreeAddress(ExactInteger numerator, ExactInteger denominator, ExactInteger offset) {
    static final String NAME = "TREE(3)";

    static ExactInteger of(ExactInteger numerator, ExactInteger denominator, ExactInteger offset) {
        if (denominator.signum() <= 0) throw new ArithmeticException("Nonpositive chart denominator");
        if (numerator.signum() == 0) return offset;
        if (!denominator.equals(ExactInteger.ONE)) {
            ExactInteger common = gcd(numerator.abs(), denominator);
            numerator = numerator.divide(common);
            denominator = denominator.divide(common);
        }
        return new ExactInteger(new TreeAddress(numerator, denominator, offset));
    }

    static ExactInteger parse(String text) {
        int at = text.indexOf(NAME);
        String coefficient = text.substring(0, at).strip();
        String divisor = text.substring(at + NAME.length()).strip();
        if (!coefficient.isEmpty() && !coefficient.endsWith("*") || !divisor.isEmpty() && !divisor.startsWith("/")) {
            throw new NumberFormatException("Use TREE(3), coefficient*TREE(3)/divisor, or a signed offset");
        }
        ExactInteger top = coefficient.isEmpty() ? ExactInteger.ONE
                : ExactInteger.parse(coefficient.substring(0, coefficient.length() - 1));
        ExactInteger bottom = divisor.isEmpty() ? ExactInteger.ONE : ExactInteger.parse(divisor.substring(1));
        if (top.isNamed() || bottom.isNamed()) throw new NumberFormatException("Chart scale requires concrete integers");
        return of(top, bottom, ExactInteger.ZERO);
    }

    ExactInteger add(TreeAddress other) {
        ExactInteger local = offset.add(other.offset);
        if (denominator.equals(other.denominator)) return of(numerator.add(other.numerator), denominator, local);
        return of(numerator.multiply(other.denominator).add(other.numerator.multiply(denominator)),
                denominator.multiply(other.denominator), local);
    }

    ExactInteger addOffset(ExactInteger amount) {
        return amount.signum() == 0 ? new ExactInteger(this)
                : new ExactInteger(new TreeAddress(numerator, denominator, offset.add(amount)));
    }

    ExactInteger negate() {
        return new ExactInteger(new TreeAddress(numerator.negate(), denominator, offset.negate()));
    }

    ExactInteger[] divide(ExactInteger divisor) {
        ExactInteger positive = divisor.abs();
        var qr = offset.divideAndRemainder(positive);
        // Division truncates the ordered chart position. Only the local offset has a grid residue.
        if (qr[1].signum() != 0 && qr[1].signum() != numerator.signum()) {
            var direction = ExactInteger.of(numerator.signum());
            qr[0] = qr[0].subtract(direction);
            qr[1] = qr[1].add(positive.multiply(direction));
        }
        return new ExactInteger[]{
                of(divisor.signum() > 0 ? numerator : numerator.negate(), denominator.multiply(positive),
                        divisor.signum() > 0 ? qr[0] : qr[0].negate()), qr[1]};
    }

    int compare(TreeAddress other) {
        int order = denominator.equals(other.denominator) ? numerator.compareTo(other.numerator)
                : numerator.multiply(other.denominator).compareTo(other.numerator.multiply(denominator));
        return order == 0 ? offset.compareTo(other.offset) : order;
    }

    String label(int budget) {
        String scale = numerator.abs().equals(ExactInteger.ONE) ? "" : numerator.abs().summary(budget) + "*";
        String divisor = denominator.equals(ExactInteger.ONE) ? "" : "/" + denominator.summary(budget);
        return (numerator.signum() < 0 ? "-" : "") + scale + NAME + divisor;
    }

    private static ExactInteger gcd(ExactInteger first, ExactInteger second) {
        while (second.signum() != 0 && !second.equals(ExactInteger.ONE)) {
            ExactInteger next = first.remainder(second);
            first = second;
            second = next;
        }
        return second.signum() == 0 ? first : ExactInteger.ONE;
    }
}
