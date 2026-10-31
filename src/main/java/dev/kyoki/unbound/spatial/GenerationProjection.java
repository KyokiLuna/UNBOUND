package dev.kyoki.unbound.spatial;



/** Checked projection into the finite vanilla-band sampling chart, never a narrowing of an arbitrary logical axis. */
public final class GenerationProjection {
    private static final int SAMPLE_HALF_BLOCKS = 4096;
    private static final ExactInteger SAMPLE_LIMIT = ExactInteger.of(SAMPLE_HALF_BLOCKS);
    private GenerationProjection() { }

    public static int sampleY(java.math.BigInteger y,int p) { return sampleY(ExactInteger.of(y),p); }
    public static int verticalOffset(java.math.BigInteger y) { return verticalOffset(ExactInteger.of(y)); }
    public static int physicalY(java.math.BigInteger y,int p) { return physicalY(ExactInteger.of(y),p); }
    public static int physicalYClamped(java.math.BigInteger y,int p,int bottom,int top) { return physicalYClamped(ExactInteger.of(y),p,bottom,top); }
    public static int sampleY(ExactInteger ySector, int physicalY) {
        return sampleY(new VerticalOrigin(ySector), physicalY);
    }

    public static int sampleY(VerticalOrigin origin, int physicalY) {
        return bounded(origin.originBlock().add(ExactInteger.of(physicalY)));
    }

    /** The origin was checked once while capturing the immutable finite native sampling chart. */
    public static int sampleYFromCheckedOffset(int offset, int physicalY) {
        int value = Math.addExact(offset, physicalY);
        if (offset < -SAMPLE_HALF_BLOCKS || offset > SAMPLE_HALF_BLOCKS || value < -SAMPLE_HALF_BLOCKS || value > SAMPLE_HALF_BLOCKS)
            throw new IllegalArgumentException("Position is outside the finite vanilla-stratum sampling chart");
        return value;
    }

    public static int verticalOffset(ExactInteger ySector) { return verticalOffset(new VerticalOrigin(ySector)); }
    public static int verticalOffset(VerticalOrigin origin) { return bounded(origin.originBlock()); }

    public static int physicalY(ExactInteger ySector, int sourceY) {
        return physicalY(new VerticalOrigin(ySector), sourceY);
    }

    public static int physicalY(VerticalOrigin origin, int sourceY) {
        return bounded(ExactInteger.of(sourceY).subtract(origin.originBlock()));
    }

    /** A value outside a wholly VOID window is represented by its nearest physical boundary. */
    public static int physicalYClamped(ExactInteger ySector, int sourceY, int bottom, int top) {
        return physicalYClamped(new VerticalOrigin(ySector), sourceY, bottom, top);
    }

    public static int physicalYClamped(VerticalOrigin origin, int sourceY, int bottom, int top) {
        if (bottom >= top) throw new IllegalArgumentException("empty physical window");
        ExactInteger physical = ExactInteger.of(sourceY).subtract(origin.originBlock());
        return physical.max(ExactInteger.of(bottom)).min(ExactInteger.of(top)).intValueExact();
    }

    private static int bounded(ExactInteger chartCoordinate) {
        if (chartCoordinate.compareTo(SAMPLE_LIMIT.negate()) < 0 || chartCoordinate.compareTo(SAMPLE_LIMIT) > 0)
            throw new IllegalArgumentException("Position is outside the finite vanilla-stratum sampling chart");
        return chartCoordinate.intValueExact();
    }
}
