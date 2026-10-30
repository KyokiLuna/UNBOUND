package dev.kyoki.unbound.spatial;


import java.util.Optional;

/** Selects logical vertical content without ever narrowing the logical origin. */
public interface Stratum {
    Stratum VANILLA = new Band(ExactInteger.of(-64), ExactInteger.of(320));
    Stratum ALL = (sector, bottom, top) -> Optional.of(new PhysicalBand(bottom, top));
    Stratum VOID = (sector, bottom, top) -> {
        checkWindow(bottom, top);
        return Optional.empty();
    };

    /** Intersection of this stratum with the physical window of a vertical sector. */
    Optional<PhysicalBand> physicalBand(ExactInteger ySector, int bottom, int top);
    default Optional<PhysicalBand> physicalBand(java.math.BigInteger ySector,int bottom,int top) { return physicalBand(ExactInteger.of(ySector),bottom,top); }

    record PhysicalBand(int minY, int maxYExclusive) {
        public PhysicalBand { checkWindow(minY, maxYExclusive); }
    }

    /** A bounded content band; extensions can implement other content-selection policies. */
    record Band(ExactInteger minY, ExactInteger maxYExclusive) implements Stratum {
        public Band(java.math.BigInteger min,java.math.BigInteger max) { this(ExactInteger.of(min),ExactInteger.of(max)); }
        public Band {
            if (minY.compareTo(maxYExclusive) >= 0) throw new IllegalArgumentException("empty logical band");
        }
        @Override public Optional<PhysicalBand> physicalBand(ExactInteger ySector, int bottom, int top) {
            checkWindow(bottom, top);
            ExactInteger origin = ySector.multiply(ExactInteger.of(FrameConstants.Y_SECTOR_BLOCKS));
            ExactInteger lo = minY.subtract(origin).max(ExactInteger.of(bottom));
            ExactInteger hi = maxYExclusive.subtract(origin).min(ExactInteger.of(top));
            if (lo.compareTo(hi) >= 0) return Optional.empty();
            // Both endpoints are bounded by the caller's physical window before exact conversion.
            return Optional.of(new PhysicalBand(lo.intValueExact(), hi.intValueExact()));
        }
    }

    /** A lower half-space, intersected exactly before returning bounded physical endpoints. */
    record Below(ExactInteger maxYExclusive) implements Stratum {
        public Below(java.math.BigInteger max) { this(ExactInteger.of(max)); }
        @Override public Optional<PhysicalBand> physicalBand(ExactInteger ySector, int bottom, int top) {
            checkWindow(bottom, top);
            ExactInteger origin = ySector.multiply(ExactInteger.of(FrameConstants.Y_SECTOR_BLOCKS));
            ExactInteger hi = maxYExclusive.subtract(origin).min(ExactInteger.of(top));
            if (hi.compareTo(ExactInteger.of(bottom)) <= 0) return Optional.empty();
            return Optional.of(new PhysicalBand(bottom, hi.intValueExact()));
        }
    }

    private static void checkWindow(int bottom, int top) {
        if (bottom >= top) throw new IllegalArgumentException("empty physical window");
    }
}
