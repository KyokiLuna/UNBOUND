package dev.kyoki.unbound.simulation;

import net.minecraft.util.math.random.Random;

/** Bounded native clock arithmetic; none of these numbers are logical coordinates. */
public final class CatchUpTiming {
    private CatchUpTiming() { }
    public static long elapsed(long last, long now) { return last >= 0 && now > last ? now-last : 0; }
    public static long trials(long elapsed, int speed) {
        if (elapsed <= 0 || speed <= 0) return 0;
        return elapsed > Long.MAX_VALUE/speed ? Long.MAX_VALUE : elapsed*speed;
    }
    /** Geometric skip over uniform choices of a 4,096-voxel section. */
    public static long failuresBeforeHit(Random random, double probability) {
        if (!(probability > 0 && probability <= 1)) throw new IllegalArgumentException("probability");
        if (probability == 1) return 0;
        double failures = Math.floor(Math.log1p(-random.nextDouble()) / Math.log1p(-probability));
        return failures >= Long.MAX_VALUE ? Long.MAX_VALUE : (long)failures;
    }
}
