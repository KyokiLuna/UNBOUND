package dev.kyoki.unbound.worldgen;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.apache.commons.lang3.mutable.MutableDouble;

/** One native interpolation tile's horizontal nearest-center work, warmed only after native apply. */
public final class AquiferNeighborhood {
    // 192 longs + two 192-int arrays, headers, this object and the holder fit in 3.25 KiB.
    static final long RETAINED_BYTES = 3328;
    private long[] centers;
    private int[] horizontalDistances, centerYs;
    private int tileX, tileZ, gridY, valid;
    private boolean busy;
    private final MutableDouble barrierNoise = new MutableDouble();

    /** Captured by the existing trusted-router constructor hook; foreign workers always fall back. */
    public interface Source { boolean unbound$nativeAquiferOwner(); }

    /** Thin access to the original native implementation; random initialization is never replaced. */
    public interface Native {
        long[] unbound$centers();
        int unbound$index(int x, int y, int z);
        AquiferSampler.FluidLevelSampler unbound$fluids();
        AquiferSampler.FluidLevel unbound$water(long center);
        double unbound$density(DensityFunction.NoisePos pos, MutableDouble holder,
                AquiferSampler.FluidLevel a, AquiferSampler.FluidLevel b);
        void unbound$fluidTick(boolean needed);
        double unbound$tickThreshold();
    }

    public boolean begin() {
        if (busy) return false;
        busy = true;
        return true;
    }

    public void end() { busy = false; }

    public boolean ready(int x, int y, int z) {
        return valid != 0 && tileX == (x >> 2) && tileZ == (z >> 2)
                && gridY == Math.floorDiv(y + 1, 12) && (valid & 1 << slot(x, z)) != 0;
    }

    /** No random/noise callbacks and no center creation: a miss has already run native apply fully. */
    public void warm(Native nativeSampler, int x, int y, int z) {
        int gx = Math.floorDiv(x - 5, 16), gy = Math.floorDiv(y + 1, 12), gz = Math.floorDiv(z - 5, 16);
        long[] positions = nativeSampler.unbound$centers();
        for (int u = 0; u <= 1; u++) for (int v = -1; v <= 1; v++) for (int w = 0; w <= 1; w++)
            if (positions[nativeSampler.unbound$index(gx + u, gy + v, gz + w)] == Long.MAX_VALUE) return;
        if (centers == null) {
            centers = new long[192]; horizontalDistances = new int[192]; centerYs = new int[192];
        }
        if (tileX != (x >> 2) || tileZ != (z >> 2) || gridY != gy) {
            tileX = x >> 2; tileZ = z >> 2; gridY = gy; valid = 0;
        }
        int index = slot(x, z) * 12;
        // Candidates differ even inside a tile at the (x-5)/16 and (z-5)/16 boundaries.
        for (int u = 0; u <= 1; u++) for (int v = -1; v <= 1; v++) for (int w = 0; w <= 1; w++) {
            long center = positions[nativeSampler.unbound$index(gx + u, gy + v, gz + w)];
            int dx = BlockPos.unpackLongX(center) - x, dz = BlockPos.unpackLongZ(center) - z;
            centers[index] = center;
            horizontalDistances[index] = dx * dx + dz * dz;
            centerYs[index++] = BlockPos.unpackLongY(center);
        }
        valid |= 1 << slot(x, z);
    }

    /** Native prefix/suffix and candidate order, with only dx²+dz² reused for the same exact X/Z. */
    public BlockState apply(Native nativeSampler, DensityFunction.NoisePos pos, double density) {
        int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
        if (density > 0.0) { nativeSampler.unbound$fluidTick(false); return null; }
        var fluid = nativeSampler.unbound$fluids().getFluidLevel(x, y, z);
        if (fluid.getBlockState(y).isOf(Blocks.LAVA)) {
            nativeSampler.unbound$fluidTick(false); return Blocks.LAVA.getDefaultState();
        }
        int first = Integer.MAX_VALUE, second = Integer.MAX_VALUE, third = Integer.MAX_VALUE;
        long a = 0, b = 0, c = 0;
        int start = slot(x, z) * 12;
        for (int index = start; index < start + 12; index++) {
            int dy = centerYs[index] - y;
            int distance = horizontalDistances[index] + dy * dy;
            long center = centers[index];
            // Native uses >=, so a later tied candidate displaces an earlier one.
            if (first >= distance) {
                c = b; b = a; a = center; third = second; second = first; first = distance;
            } else if (second >= distance) {
                c = b; b = center; third = second; second = distance;
            } else if (third >= distance) { c = center; third = distance; }
        }
        var fluidA = nativeSampler.unbound$water(a);
        double d = maxDistance(first, second);
        var state = fluidA.getBlockState(y);
        if (d <= 0.0) {
            nativeSampler.unbound$fluidTick(d >= nativeSampler.unbound$tickThreshold()); return state;
        }
        if (state.isOf(Blocks.WATER)
                && nativeSampler.unbound$fluids().getFluidLevel(x, y - 1, z).getBlockState(y - 1).isOf(Blocks.LAVA)) {
            nativeSampler.unbound$fluidTick(true); return state;
        }
        // The native density calls share one lazy noise sample for this block only.
        // The interpolation hook keeps nested calls on vanilla's own stack. Reset
        // before use so even a failed previous callback cannot supply this block.
        var holder = busy ? barrierNoise : new MutableDouble();
        holder.setValue(Double.NaN);
        var fluidB = nativeSampler.unbound$water(b);
        double e = d * nativeSampler.unbound$density(pos, holder, fluidA, fluidB);
        if (density + e > 0.0) { nativeSampler.unbound$fluidTick(false); return null; }
        var fluidC = nativeSampler.unbound$water(c);
        double f = maxDistance(first, third);
        if (f > 0.0 && density + d * f * nativeSampler.unbound$density(pos, holder, fluidA, fluidC) > 0.0) {
            nativeSampler.unbound$fluidTick(false); return null;
        }
        double g = maxDistance(second, third);
        if (g > 0.0 && density + d * g * nativeSampler.unbound$density(pos, holder, fluidB, fluidC) > 0.0) {
            nativeSampler.unbound$fluidTick(false); return null;
        }
        nativeSampler.unbound$fluidTick(true); return state;
    }

    private static int slot(int x, int z) { return ((x & 3) << 2) | (z & 3); }
    private static double maxDistance(int a, int b) { return 1.0 - (double)Math.abs(b - a) / 25.0; }
}
