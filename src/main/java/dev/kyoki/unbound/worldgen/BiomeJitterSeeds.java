package dev.kyoki.unbound.worldgen;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Objects;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.SeedMixer;

/** Exact logical biome-cell jitter, memoized only on the native worker performing the sampling. */
public final class BiomeJitterSeeds {
    private static final long SALT = 0x42494f4d4546555aL;
    private static final int WORKER_BYTES = 32 << 10;
    private static final SeedSource EXACT = (context, seed, x, y, z) -> context.seed(seed, SALT,
            Math.multiplyExact(x, 4), Math.multiplyExact(y, 4), Math.multiplyExact(z, 4));
    private static final ThreadLocal<WorkerCache> WORKER = ThreadLocal.withInitial(() -> new WorkerCache(WORKER_BYTES, EXACT));

    private BiomeJitterSeeds() { }

    // Jitter on each axis lies in [-0.45, 0.45]. The nearest point in that box gives
    // a lower bound using the same monotone floating-point operations as squared().
    private record Corner(int index, double dx, double dy, double dz, double lower) { }
    private static final Corner[][] SEARCH = searchOrder();

    private static Corner[][] searchOrder() {
        var order = new Corner[64][8];
        for (int offset = 0; offset < order.length; offset++) {
            for (int i = 0; i < 8; i++) {
                double dx = (offset >> 4) * .25 - (i >> 2);
                double dy = ((offset >> 2) & 3) * .25 - ((i >> 1) & 1);
                double dz = (offset & 3) * .25 - (i & 1);
                order[offset][i] = new Corner(i, dx, dy, dz, lower(dx) + lower(dy) + lower(dz));
            }
            Arrays.sort(order[offset], java.util.Comparator.comparingDouble(Corner::lower));
        }
        return order;
    }

    private static double lower(double d) {
        return MathHelper.square(Math.max(0, Math.abs(d) - 0.45));
    }

    public static RegistryEntry<Biome> sample(GenerationContext context, BiomeAccess.Storage storage, long seed, BlockPos pos) {
        int x = pos.getX() - 2, y = pos.getY() - 2, z = pos.getZ() - 2;
        int corner = WORKER.get().closest(context, seed, x, y, z);
        return storage.getBiomeForNoiseGen((x >> 2) + (corner >> 2),
                (y >> 2) + ((corner >> 1) & 1), (z >> 2) + (corner & 1));
    }

    public static long seed(GenerationContext context, long sourceSeed, int cellX, int cellY, int cellZ) {
        return WORKER.get().seed(context, sourceSeed, cellX, cellY, cellZ);
    }

    public static double distance(GenerationContext context, long sourceSeed, int cellX, int cellY, int cellZ,
                                  double dx, double dy, double dz) {
        long mixed = seed(context, sourceSeed, cellX, cellY, cellZ);
        return squared(mixed, sourceSeed, dx, dy, dz);
    }

    private static double squared(long mixed, long sourceSeed, double dx, double dy, double dz) {
        double a = fuzz(mixed);
        mixed = SeedMixer.mixSeed(mixed, sourceSeed);
        double b = fuzz(mixed);
        mixed = SeedMixer.mixSeed(mixed, sourceSeed);
        double c = fuzz(mixed);
        return MathHelper.square(dx + a) + MathHelper.square(dy + b) + MathHelper.square(dz + c);
    }

    private static double fuzz(long seed) {
        return ((double)Math.floorMod(seed >> 24, 1024) / 1024.0 - 0.5) * 0.9;
    }

    @FunctionalInterface
    interface SeedSource {
        long seed(GenerationContext context, long sourceSeed, int cellX, int cellY, int cellZ);
    }

    /** Fixed arrays bound retained bytes; collisions replace entries and never stand in for exact keys. */
    static final class WorkerCache {
        // Conservative object/array headers, references and weak-owner accounting, including alignment.
        private static final int FIXED_BYTES = 512;
        private static final int ENTRY_BYTES = 2 * Long.BYTES + 3 * Integer.BYTES + Byte.BYTES;
        private final long[] sourceSeeds;
        private final long[] seeds;
        private final int[] xs;
        private final int[] ys;
        private final int[] zs;
        private final byte[] tags;
        private final SeedSource exact;
        private final int mask;
        private WeakReference<GenerationContext> owner;

        WorkerCache(int byteBudget, SeedSource exact) {
            if (byteBudget < FIXED_BYTES + ENTRY_BYTES) throw new IllegalArgumentException("Biome seed budget cannot hold one entry");
            int slots = (byteBudget - FIXED_BYTES) / ENTRY_BYTES;
            int capacity = Integer.highestOneBit(slots);
            this.exact = Objects.requireNonNull(exact);
            sourceSeeds = new long[capacity];
            seeds = new long[capacity];
            xs = new int[capacity];
            ys = new int[capacity];
            zs = new int[capacity];
            tags = new byte[capacity];
            mask = capacity - 1;
        }

        long seed(GenerationContext context, long sourceSeed, int cellX, int cellY, int cellZ) {
            return lookup(context, sourceSeed, cellX, cellY, cellZ, prepare(context));
        }

        private byte prepare(GenerationContext context) {
            Objects.requireNonNull(context);
            if (owner == null || owner.get() != context) {
                Arrays.fill(tags, (byte)0);
                owner = new WeakReference<>(context);
            }
            return context.canonicalY() ? (byte)2 : (byte)1;
        }

        private long lookup(GenerationContext context, long sourceSeed, int cellX, int cellY, int cellZ, byte tag) {
            int index = index(sourceSeed, cellX, cellY, cellZ, tag) & mask;
            if (tags[index] == tag && sourceSeeds[index] == sourceSeed
                    && xs[index] == cellX && ys[index] == cellY && zs[index] == cellZ) {
                return seeds[index];
            }
            // No address is rejected by the cache: a miss always uses the accepted exact derivation.
            long seed = exact.seed(context, sourceSeed, cellX, cellY, cellZ);
            sourceSeeds[index] = sourceSeed;
            xs[index] = cellX;
            ys[index] = cellY;
            zs[index] = cellZ;
            seeds[index] = seed;
            tags[index] = tag;
            return seed;
        }

        /** Coordinates are already shifted by the native two-block offset. */
        int closest(GenerationContext context, long sourceSeed, int x, int y, int z) {
            int bx = x >> 2, by = y >> 2, bz = z >> 2;
            // Even a discarded upper corner must have a representable block coordinate.
            Math.multiplyExact(bx + 1, 4);
            Math.multiplyExact(by + 1, 4);
            Math.multiplyExact(bz + 1, 4);
            byte tag = prepare(context);
            var order = SEARCH[((x & 3) << 4) | ((y & 3) << 2) | (z & 3)];
            int winner = 0;
            double best = Double.POSITIVE_INFINITY;
            for (var candidate : order) {
                if (candidate.lower > best) break;
                int i = candidate.index;
                long mixed = lookup(context, sourceSeed, bx + (i >> 2), by + ((i >> 1) & 1), bz + (i & 1), tag);
                double d = squared(mixed, sourceSeed, candidate.dx, candidate.dy, candidate.dz);
                if (d < best || d == best && i < winner) {
                    best = d;
                    winner = i;
                }
            }
            return winner;
        }

        int retainedBytes() { return FIXED_BYTES + tags.length * ENTRY_BYTES; }

        private static int index(long sourceSeed, int x, int y, int z, byte tag) {
            long hash = sourceSeed ^ (long)x * 0x9e3779b97f4a7c15L ^ (long)y * 0xc2b2ae3d27d4eb4fL
                    ^ (long)z * 0x165667b19e3779f9L ^ tag;
            hash = (hash ^ (hash >>> 30)) * 0xbf58476d1ce4e5b9L;
            hash = (hash ^ (hash >>> 27)) * 0x94d049bb133111ebL;
            return (int)(hash ^ (hash >>> 31));
        }
    }
}
