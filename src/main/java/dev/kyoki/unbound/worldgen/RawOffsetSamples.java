package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Objects;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;

/** Exact native noise samples hidden inside opaque chart leaves; never changes their density graph. */
public final class RawOffsetSamples {
    private static final int BYTE_BUDGET = 32 << 10;
    private static final ThreadLocal<WorkerCache> WORKER = new ThreadLocal<>();

    private RawOffsetSamples() { }

    static double blend(GenerationContext context, int x, int y, int z, GenerationAtlas.Noise3D sampler) {
        WorkerCache cache = worker();
        var previous = cache.enter(context);
        try { return GenerationContext.raw(() -> context.address().blend(x, y, z, sampler)); }
        finally { cache.leave(previous); }
    }

    /** Only a verified native tile graph may keep the caller's CURRENT scope while sampling its charts. */
    static double blendNativeChart(GenerationContext context, int x, int y, int z, GenerationAtlas.Noise3D sampler) {
        WorkerCache cache = worker();
        var previous = cache.enter(context);
        try { return context.address().blend(x, y, z, sampler); }
        finally { cache.leave(previous); }
    }

    /** Cache only the completed pure leaf value, after its source-Y/coordinate checks. */
    static double blendNativeInterpolated(GenerationContext context, InterpolatedNoiseSampler source,
                                         int x, int y, int z, GenerationAtlas.Noise3D sampler) {
        WorkerCache cache = worker();
        var density = cache.nativeDensity;
        if (density != null) {
            double ready = density.grid.sample(context, source, x, y, z);
            if (!Double.isNaN(ready)) {
                density.used = true;
                return ready;
            }
        }
        var previous = cache.enter(context);
        try { return cache.blend(source, context.address(), x, y, z, sampler); }
        finally { cache.leave(previous); }
    }

    /** The native sampler may use this result only during this exact private NOISE fill. */
    static boolean withNativeDensity(GenerationContext context, Chunk target, NativeBaseNoiseHost.Grid candidate, Runnable fill) {
        var admitted = candidate != null && candidate.matches(context, target) ? new NativeDensity(candidate) : null;
        WorkerCache cache = WORKER.get();
        if (cache == null && admitted == null) {
            fill.run();
            return false;
        }
        if (cache == null) cache = worker();
        var previous = cache.nativeDensity;
        cache.nativeDensity = admitted;
        try {
            fill.run();
            return admitted != null && admitted.used;
        } finally { cache.nativeDensity = previous; }
    }

    private static final class NativeDensity {
        final NativeBaseNoiseHost.Grid grid;
        boolean used;
        NativeDensity(NativeBaseNoiseHost.Grid grid) { this.grid = grid; }
    }

    private static WorkerCache worker() {
        WorkerCache cache = WORKER.get();
        if (cache == null) { cache = new WorkerCache(BYTE_BUDGET, RawOffsetSamples::uncached); WORKER.set(cache); }
        return cache;
    }

    /** DensityFunctionTypes.Offset.sample: native scale, noise invocation, then native amplitude. */
    public static double offset(DensityFunction.Noise noise, double x, double y, double z) {
        return noise.sample(x * 0.25, y * 0.25, z * 0.25) * 4.0;
    }

    /** One lookup after the native node has applied all shifts, scales and rarity adjustments. */
    public static double sample(DensityFunction.Noise noise, double x, double y, double z) {
        WorkerCache cache = WORKER.get();
        // Native worlds share these workers after logical generation. An inactive leaf scope
        // needs neither the memo's worker check nor its virtual miss callback.
        return cache == null || cache.active == null ? uncached(noise, x, y, z) : cache.sample(noise, x, y, z);
    }

    private static double uncached(DensityFunction.Noise noise, double x, double y, double z) {
        return noise.noise() == null ? 0.0 : noise.noise().sample(x, y, z);
    }

    @FunctionalInterface interface NativeSample {
        double sample(DensityFunction.Noise noise, double x, double y, double z);
    }

    static final class WorkerCache {
        // Conservative object/array headers, references and alignment; references assume eight bytes.
        private static final int FIXED_BYTES = 512;
        private static final int SLOT_BYTES = 8 + 3 * Long.BYTES + Double.BYTES + 1;
        private final Thread worker = Thread.currentThread();
        private final NativeSample nativeSample;
        private final Object[] keys;
        private final long[] xs, ys, zs;
        private final double[] values;
        private final boolean[] occupied;
        private WeakReference<GenerationContext> owner = new WeakReference<>(null);
        private WeakReference<GenerationContext> active;
        private NativeDensity nativeDensity;

        WorkerCache(int byteBudget, NativeSample nativeSample) {
            int slots = Integer.highestOneBit((byteBudget - FIXED_BYTES) / SLOT_BYTES);
            if (slots <= 0) throw new IllegalArgumentException("Insufficient offset memo byte budget");
            this.nativeSample = Objects.requireNonNull(nativeSample);
            keys = new Object[slots]; xs = new long[slots]; ys = new long[slots]; zs = new long[slots];
            values = new double[slots]; occupied = new boolean[slots];
        }

        WeakReference<GenerationContext> enter(GenerationContext context) {
            requireWorker(); Objects.requireNonNull(context);
            var previous = active;
            if (owner.get() != context) replaceOwner(new WeakReference<>(context));
            active = owner;
            return previous;
        }

        void leave(WeakReference<GenerationContext> previous) { requireWorker(); active = previous; }

        double sample(DensityFunction.Noise noise, double x, double y, double z) {
            requireWorker();
            if (active == null || active.get() == null) return nativeSample.sample(noise, x, y, z);
            if (owner != active) replaceOwner(active);
            long xb = Double.doubleToRawLongBits(x), yb = Double.doubleToRawLongBits(y), zb = Double.doubleToRawLongBits(z);
            long hash = mix(System.identityHashCode(noise)) ^ mix(xb) ^ Long.rotateLeft(mix(yb), 21) ^ Long.rotateLeft(mix(zb), 42);
            int index = (int)hash & (keys.length - 1);
            if (occupied[index] && keys[index] == noise && xs[index] == xb && ys[index] == yb && zs[index] == zb)
                return values[index];
            var requested = active;
            double result = nativeSample.sample(noise, x, y, z);
            // A reentrant sampler may have filled this slot for another frame.
            // Return our value without publishing it under that frame.
            if (owner != requested) return result;
            keys[index] = noise; xs[index] = xb; ys[index] = yb; zs[index] = zb; values[index] = result; occupied[index] = true;
            return result;
        }

        double blend(InterpolatedNoiseSampler source, GenerationAtlas.Context address, int x, int y, int z,
                     GenerationAtlas.Noise3D sampler) {
            requireWorker();
            if (active == null || active.get() == null || source.getClass() != InterpolatedNoiseSampler.class)
                return address.blend(x, y, z, sampler);
            if (owner != active) replaceOwner(active);
            // This key is the exact native kernel, never Leaf/context/generator/world. Its class
            // cannot collide by identity with DensityFunction.Noise keys in this same table.
            long xb = x, yb = y, zb = z;
            long hash = mix(System.identityHashCode(source)) ^ mix(xb) ^ Long.rotateLeft(mix(yb), 21) ^ Long.rotateLeft(mix(zb), 42);
            int index = (int)hash & (keys.length - 1);
            if (occupied[index] && keys[index] == source && xs[index] == xb && ys[index] == yb && zs[index] == zb)
                return values[index];
            var requested = active;
            double result = address.blend(x, y, z, sampler);
            // A nested leaf may have temporarily selected another context in the shared table.
            if (owner != requested) replaceOwner(requested);
            keys[index] = source; xs[index] = xb; ys[index] = yb; zs[index] = zb; values[index] = result; occupied[index] = true;
            return result;
        }

        int retainedBytes() { return FIXED_BYTES + keys.length * SLOT_BYTES; }

        private void replaceOwner(WeakReference<GenerationContext> replacement) {
            Arrays.fill(keys, null); Arrays.fill(occupied, false); owner = replacement;
        }

        private void requireWorker() {
            if (Thread.currentThread() != worker) throw new IllegalStateException("Offset memo belongs to another native worker");
        }

        private static long mix(long value) {
            value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
            value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
            return value ^ (value >>> 31);
        }
    }
}
