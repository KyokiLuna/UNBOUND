package dev.kyoki.unbound.spatial;



/** Finite vanilla reference sampling address, independent of the current physical frame. */
public record VanillaGenerationPosition(int x, int z) {
    public VanillaGenerationPosition {
        check(ExactInteger.of(x)); check(ExactInteger.of(z));
    }
    public static VanillaGenerationPosition from(LogicalBlockKey key) {
        check(key.x()); check(key.z());
        return new VanillaGenerationPosition(key.x().intValueExact(), key.z().intValueExact());
    }
    private static void check(ExactInteger value) {
        ExactInteger limit = ExactInteger.of(PhysicalPosition.HORIZONTAL_LIMIT);
        if (value.compareTo(limit.negate()) < 0 || value.compareTo(limit) >= 0) {
            throw new IllegalArgumentException("Logical terrain address exceeds vanilla reference sampling; arbitrary-distance generation is not implemented");
        }
    }
}
