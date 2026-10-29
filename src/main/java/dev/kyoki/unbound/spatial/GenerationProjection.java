package dev.kyoki.unbound.spatial;

import java.math.BigInteger;

/** Checked projection into the finite vanilla-band sampling chart, never a narrowing of an arbitrary logical axis. */
public final class GenerationProjection {
    private static final BigInteger Y_SECTOR = BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS);
    private static final BigInteger SAMPLE_LIMIT = BigInteger.valueOf(4096);
    private GenerationProjection() { }

    public static int sampleY(BigInteger ySector, int physicalY) {
        return bounded(ySector.multiply(Y_SECTOR).add(BigInteger.valueOf(physicalY)));
    }

    public static int verticalOffset(BigInteger ySector) { return bounded(ySector.multiply(Y_SECTOR)); }

    public static int physicalY(BigInteger ySector, int sourceY) {
        return bounded(BigInteger.valueOf(sourceY).subtract(ySector.multiply(Y_SECTOR)));
    }

    /** A value outside a wholly VOID window is represented by its nearest physical boundary. */
    public static int physicalYClamped(BigInteger ySector, int sourceY, int bottom, int top) {
        if (bottom >= top) throw new IllegalArgumentException("empty physical window");
        BigInteger physical = BigInteger.valueOf(sourceY).subtract(ySector.multiply(Y_SECTOR));
        return physical.max(BigInteger.valueOf(bottom)).min(BigInteger.valueOf(top)).intValueExact();
    }

    private static int bounded(BigInteger chartCoordinate) {
        if (chartCoordinate.compareTo(SAMPLE_LIMIT.negate()) < 0 || chartCoordinate.compareTo(SAMPLE_LIMIT) > 0)
            throw new IllegalArgumentException("Position is outside the finite vanilla-stratum sampling chart");
        return chartCoordinate.intValueExact();
    }
}
