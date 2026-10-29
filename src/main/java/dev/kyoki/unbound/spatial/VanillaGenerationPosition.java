package dev.kyoki.unbound.spatial;

import java.math.BigInteger;

/** Finite vanilla reference sampling address, independent of the current physical frame. */
public record VanillaGenerationPosition(int x, int z) {
    public VanillaGenerationPosition {
        check(BigInteger.valueOf(x)); check(BigInteger.valueOf(z));
    }
    public static VanillaGenerationPosition from(LogicalBlockKey key) {
        check(key.x()); check(key.z());
        return new VanillaGenerationPosition(key.x().intValueExact(), key.z().intValueExact());
    }
    private static void check(BigInteger value) {
        BigInteger limit = BigInteger.valueOf(PhysicalPosition.HORIZONTAL_LIMIT);
        if (value.compareTo(limit.negate()) < 0 || value.compareTo(limit) >= 0) {
            throw new IllegalArgumentException("Logical terrain address exceeds vanilla reference sampling; arbitrary-distance generation is not implemented");
        }
    }
}
