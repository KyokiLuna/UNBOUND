package dev.kyoki.unbound.spatial;

/** Inclusive finite native predicate bounds evaluated without narrowing any logical coordinate. */
public final class ExactPredicateRanges {
    private ExactPredicateRanges() { }
    public static boolean test(ExactDecimal value, Double min, Double max) {
        return lower(value, min) && upper(value, max);
    }
    /** A bounded native coordinate is an offset; its exact logical origin never enters a primitive. */
    public static boolean coordinate(ExactInteger sector, int blocksPerSector, double offset, Double min, Double max) {
        if (blocksPerSector <= 0) throw new IllegalArgumentException("Invalid coordinate unit");
        return test(ExactDecimal.of(sector.multiply(ExactInteger.of(blocksPerSector))).add(ExactDecimal.of(offset)), min, max);
    }
    /** Only a checked local displacement enters vanilla's float arithmetic; huge axes stay exact. */
    public static java.util.OptionalDouble nativeDisplacement(ExactDecimal displacement) {
        if (displacement.abs().compareTo(ExactDecimal.of(2L * PhysicalPosition.HORIZONTAL_LIMIT)) > 0)
            return java.util.OptionalDouble.empty();
        return java.util.OptionalDouble.of(displacement.doubleValue()); // UNBOUND-ALLOW: checked difference within two native30M windows, never an absolute logical axis
    }
    public static boolean norm(ExactDecimal x, ExactDecimal y, ExactDecimal z, Double min, Double max) {
        if (min == null && max == null) return true;
        var squared = x.multiply(x).add(y.multiply(y)).add(z.multiply(z));
        return (min == null || Double.isNaN(min) || Double.isFinite(min) && squared.compareTo(square(min)) >= 0)
                && (max == null || Double.isNaN(max) || Double.isInfinite(max) || squared.compareTo(square(max)) <= 0);
    }
    private static ExactDecimal square(double bound) { var value = ExactDecimal.of(bound); return value.multiply(value); }
    private static boolean lower(ExactDecimal value, Double bound) {
        return bound == null || Double.isNaN(bound) || bound == Double.NEGATIVE_INFINITY
                || Double.isFinite(bound) && value.compareTo(ExactDecimal.of(bound)) >= 0;
    }
    private static boolean upper(ExactDecimal value, Double bound) {
        return bound == null || Double.isNaN(bound) || bound == Double.POSITIVE_INFINITY
                || Double.isFinite(bound) && value.compareTo(ExactDecimal.of(bound)) <= 0;
    }
}
