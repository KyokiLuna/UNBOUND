package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.MathHelper;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** Pure interpolation of one admitted native 4×8×4 cell in its cache-fill order. */
public final class NativeCellInterpolation {
    private static final int WIDTH = 4, HEIGHT = 8;
    private static final int VOLUME = WIDTH * HEIGHT * WIDTH;

    public interface Cursor {
        boolean unbound$samplesCellCache();
        void unbound$completeCellCacheCursor();
    }

    private NativeCellInterpolation() { }

    public static boolean tryFill(ChunkNoiseSampler owner, DensityFunction.EachApplier applier, DensityFunction source,
            double[] densities, double x0y0z0, double x1y0z0, double x0y1z0, double x1y1z0,
            double x0y0z1, double x1y0z1, double x0y1z1, double x1y1z1) {
        if (applier != owner || source.getClass() != ChunkNoiseSampler.DensityInterpolator.class
                || densities == null || densities.length != VOLUME || !NativeSolidCells.ownsCellFill(owner)
                || !(owner instanceof Cursor cursor) || !cursor.unbound$samplesCellCache()
                || !bounded(x0y0z0) || !bounded(x1y0z0)
                || !bounded(x0y1z0) || !bounded(x1y1z0)
                || !bounded(x0y0z1) || !bounded(x1y0z1)
                || !bounded(x0y1z1) || !bounded(x1y1z1)) return false;
        fillCube(densities, x0y0z0, x1y0z0, x0y1z0, x1y1z0, x0y0z1, x1y0z1, x0y1z1, x1y1z1);
        cursor.unbound$completeCellCacheCursor();
        return true;
    }

    private static boolean bounded(double value) {
        // Keep all three native lerp stages finite, including endpoint subtractions.
        return Math.abs(value) <= 0x1.0p1020;
    }

    static void fillCube(double[] densities, double x0y0z0, double x1y0z0, double x0y1z0, double x1y1z0,
                         double x0y0z1, double x1y0z1, double x0y1z1, double x1y1z1) {
        // MathHelper.lerp3 evaluates X, then Y, then Z. Native per-block emission
        // evaluates Y before X, so its running state cannot be reused here.
        for (int x = 0; x < WIDTH; x++) {
            double dx = (double)x / WIDTH;
            double y0z0 = MathHelper.lerp(dx, x0y0z0, x1y0z0);
            double y1z0 = MathHelper.lerp(dx, x0y1z0, x1y1z0);
            double y0z1 = MathHelper.lerp(dx, x0y0z1, x1y0z1);
            double y1z1 = MathHelper.lerp(dx, x0y1z1, x1y1z1);
            for (int y = HEIGHT - 1; y >= 0; y--) {
                double dy = (double)y / HEIGHT;
                double z0 = MathHelper.lerp(dy, y0z0, y1z0);
                double z1 = MathHelper.lerp(dy, y0z1, y1z1);
                // Keep the native Y/X/Z storage order even when sharing the X work.
                int offset = ((HEIGHT - 1 - y) * WIDTH + x) * WIDTH;
                for (int z = 0; z < WIDTH; z++) densities[offset + z] = MathHelper.lerp((double)z / WIDTH, z0, z1);
            }
        }
    }
}
