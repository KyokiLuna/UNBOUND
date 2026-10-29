package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Optional;

/** Selects logical vertical content without ever narrowing the logical origin. */
public interface Stratum {
    Stratum VANILLA = new Band(BigInteger.valueOf(-64), BigInteger.valueOf(320));
    Stratum VOID = (sector, bottom, top) -> {
        checkWindow(bottom, top);
        return Optional.empty();
    };

    /** Intersection of this stratum with the physical window of a vertical sector. */
    Optional<PhysicalBand> physicalBand(BigInteger ySector, int bottom, int top);

    record PhysicalBand(int minY, int maxYExclusive) {
        public PhysicalBand { checkWindow(minY, maxYExclusive); }
    }

    /** A bounded content band; extensions can implement other content-selection policies. */
    record Band(BigInteger minY, BigInteger maxYExclusive) implements Stratum {
        public Band {
            if (minY.compareTo(maxYExclusive) >= 0) throw new IllegalArgumentException("empty logical band");
        }
        @Override public Optional<PhysicalBand> physicalBand(BigInteger ySector, int bottom, int top) {
            checkWindow(bottom, top);
            BigInteger origin = ySector.multiply(BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS));
            BigInteger lo = minY.subtract(origin).max(BigInteger.valueOf(bottom));
            BigInteger hi = maxYExclusive.subtract(origin).min(BigInteger.valueOf(top));
            if (lo.compareTo(hi) >= 0) return Optional.empty();
            // Both endpoints are bounded by the caller's physical window before exact conversion.
            return Optional.of(new PhysicalBand(lo.intValueExact(), hi.intValueExact()));
        }
    }

    private static void checkWindow(int bottom, int top) {
        if (bottom >= top) throw new IllegalArgumentException("empty physical window");
    }
}
