package dev.kyoki.unbound.spatial;



/** Checked projection into the finite vanilla-band sampling chart, never a narrowing of an arbitrary logical axis. */
public final class GenerationProjection {
    private static final ExactInteger Y_SECTOR = ExactInteger.of(FrameConstants.Y_SECTOR_BLOCKS);
    private static final ExactInteger SAMPLE_LIMIT = ExactInteger.of(4096);
    private GenerationProjection() { }

    public static int sampleY(java.math.BigInteger y,int p) { return sampleY(ExactInteger.of(y),p); }
    public static int verticalOffset(java.math.BigInteger y) { return verticalOffset(ExactInteger.of(y)); }
    public static int physicalY(java.math.BigInteger y,int p) { return physicalY(ExactInteger.of(y),p); }
    public static int physicalYClamped(java.math.BigInteger y,int p,int bottom,int top) { return physicalYClamped(ExactInteger.of(y),p,bottom,top); }
    public static int sampleY(ExactInteger ySector, int physicalY) {
        return bounded(ySector.multiply(Y_SECTOR).add(ExactInteger.of(physicalY)));
    }

    public static int verticalOffset(ExactInteger ySector) { return bounded(ySector.multiply(Y_SECTOR)); }

    public static int physicalY(ExactInteger ySector, int sourceY) {
        return bounded(ExactInteger.of(sourceY).subtract(ySector.multiply(Y_SECTOR)));
    }

    /** A value outside a wholly VOID window is represented by its nearest physical boundary. */
    public static int physicalYClamped(ExactInteger ySector, int sourceY, int bottom, int top) {
        if (bottom >= top) throw new IllegalArgumentException("empty physical window");
        ExactInteger physical = ExactInteger.of(sourceY).subtract(ySector.multiply(Y_SECTOR));
        return physical.max(ExactInteger.of(bottom)).min(ExactInteger.of(top)).intValueExact();
    }

    private static int bounded(ExactInteger chartCoordinate) {
        if (chartCoordinate.compareTo(SAMPLE_LIMIT.negate()) < 0 || chartCoordinate.compareTo(SAMPLE_LIMIT) > 0)
            throw new IllegalArgumentException("Position is outside the finite vanilla-stratum sampling chart");
        return chartCoordinate.intValueExact();
    }
}
