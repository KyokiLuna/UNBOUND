package dev.kyoki.unbound.spatial;

/** Native biome temperature decisions with an exact, unbounded integer altitude. */
public final class LogicalTemperature {
    private static final ExactInteger EIGHTY = ExactInteger.of(80);
    private static final int FIRST_ALTITUDE = Float.floatToRawIntBits(81.0f);
    private static final int INFINITY = Float.floatToRawIntBits(Float.POSITIVE_INFINITY);
    private LogicalTemperature() { }

    /**
     * Preserve Biome.computeTemperature's float operations and its >=0.15f test.
     * Only bounded IEEE float candidates enter arithmetic; logical Y is compared to
     * the exact rounding midpoint and is never narrowed to a primitive.
     */
    public static boolean doesNotSnow(ExactInteger logicalY, float modifiedBase, float altitudeNoise) {
        if (logicalY.compareTo(EIGHTY) <= 0) return modifiedBase >= .15f;
        // Above80 the native expression is monotone nonincreasing for all finite
        // noise/base values. NaN/infinite inputs also have a true prefix or none.
        int low = FIRST_ALTITUDE, high = INFINITY;
        while (low < high) {
            int middle = low + ((high - low) >>> 1);
            if (warm(Float.intBitsToFloat(middle), modifiedBase, altitudeNoise)) low = middle + 1;
            else high = middle;
        }
        if (low == FIRST_ALTITUDE) return false;
        int goodBits = low - 1;
        var good = ExactDecimal.of((double)Float.intBitsToFloat(goodBits));
        // Infinity's predecessor rounds upward at the midpoint to the hypothetical
        // next finite value 2^128; IEEE overflow then produces +infinity.
        var bad = low == INFINITY ? ExactDecimal.of(ExactInteger.ONE.shiftLeft(128))
                : ExactDecimal.of((double)Float.intBitsToFloat(low));
        var midpoint = good.add(bad).divideSmall(2);
        int comparison = ExactDecimal.of(logicalY).compareTo(midpoint);
        return comparison < 0 || comparison == 0 && (goodBits & 1) == 0;
    }

    private static boolean warm(float altitude, float base, float noise) {
        return base - (noise + altitude - 80.0f) * .05f / 40.0f >= .15f;
    }
}
