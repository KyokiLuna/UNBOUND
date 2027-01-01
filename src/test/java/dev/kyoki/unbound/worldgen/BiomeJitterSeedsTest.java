package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.SeedMixer;
import org.junit.jupiter.api.Test;

class BiomeJitterSeedsTest {
    private static long exact(GenerationContext context, long sourceSeed, int x, int y, int z) {
        return context.seed(sourceSeed, 0x42494f4d4546555aL,
                Math.multiplyExact(x, 4), Math.multiplyExact(y, 4), Math.multiplyExact(z, 4));
    }

    @Test void repeatedCellsAvoidExactWorkAndEveryCollidingKeyIsVerified() {
        var sampling = new WorldgenSampling(71);
        var frame = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, ExactInteger.of(-17), ExactInteger.of(31)), ExactInteger.ZERO)
                .movedPages(-3);
        var context = sampling.logical.context(frame);
        var calls = new AtomicInteger();
        // One slot forces every distinct address, source seed and Y mode to collide.
        var cache = new BiomeJitterSeeds.WorkerCache(541, (c, seed, x, y, z) -> {
            calls.incrementAndGet();
            return exact(c, seed, x, y, z);
        });
        assertEquals(541, cache.retainedBytes());
        int[][] cells = {{-7, -11, 13}, {-6, -11, 13}, {-6, -10, 13}, {-6, -10, 14}, {-7, -11, 13}};
        for (int i = 0; i < cells.length; i++) {
            int[] cell = cells[i];
            long expected = exact(context, Long.MIN_VALUE, cell[0], cell[1], cell[2]);
            assertEquals(expected, cache.seed(context, Long.MIN_VALUE, cell[0], cell[1], cell[2]));
            assertEquals(expected, cache.seed(context, Long.MIN_VALUE, cell[0], cell[1], cell[2]));
            assertEquals(i + 1, calls.get());
        }
        assertEquals(exact(context, Long.MAX_VALUE, -7, -11, 13), cache.seed(context, Long.MAX_VALUE, -7, -11, 13));
        assertEquals(6, calls.get());
        context.withCanonicalY(() -> {
            assertEquals(exact(context, Long.MAX_VALUE, -7, -11, 13), cache.seed(context, Long.MAX_VALUE, -7, -11, 13));
            assertEquals(exact(context, Long.MAX_VALUE, -7, -11, 13), cache.seed(context, Long.MAX_VALUE, -7, -11, 13));
            return null;
        });
        assertEquals(7, calls.get());
        assertEquals(exact(context, Long.MAX_VALUE, -7, -11, 13), cache.seed(context, Long.MAX_VALUE, -7, -11, 13));
        assertEquals(8, calls.get());
        var other = new WorldgenSampling(72).logical.context(frame);
        assertEquals(exact(other, Long.MAX_VALUE, -7, -11, 13), cache.seed(other, Long.MAX_VALUE, -7, -11, 13));
        assertEquals(9, calls.get());
        assertEquals(exact(context, Long.MAX_VALUE, -7, -11, 13), cache.seed(context, Long.MAX_VALUE, -7, -11, 13));
        assertEquals(10, calls.get());
    }

    @Test void negativePageAndSymbolicContextsPreserveAcceptedJitterAndDistanceBits() {
        var sampling = new WorldgenSampling(71);
        var huge = ExactInteger.parse("2^(10^100)");
        var frame = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), huge.negate()).movedPages(-3);
        var context = sampling.logical.context(frame);
        int[][] cells = {{-1025, -769, -17}, {-1, -1, -1}, {0, 0, 0}, {3, 127, 257}};
        for (long sourceSeed : new long[]{Long.MIN_VALUE, -1, 0, Long.MAX_VALUE}) {
            for (int[] cell : cells) {
                assertExact(context, sourceSeed, cell);
                context.withCanonicalY(() -> {
                    assertExact(context, sourceSeed, cell);
                    context.withPhysicalY(() -> { assertExact(context, sourceSeed, cell); return null; });
                    assertExact(context, sourceSeed, cell);
                    return null;
                });
            }
        }
        assertFalse(context.canonicalY());
        assertThrows(ArithmeticException.class, () -> BiomeJitterSeeds.seed(context, 0, Integer.MAX_VALUE, 0, 0));
        assertThrows(ArithmeticException.class, () -> BiomeJitterSeeds.seed(context, 0, 0, Integer.MIN_VALUE, 0));
    }

    @Test void memoBudgetBoundsRetentionWithoutLimitingAdmissibleCellAddresses() {
        var sampling = new WorldgenSampling(71);
        var context = sampling.logical.context(new FrameState(
                new SimulationOrigin(WorldgenSampling.SPACE, ExactInteger.ZERO, ExactInteger.ZERO), ExactInteger.ZERO));
        var cache = new BiomeJitterSeeds.WorkerCache(32 << 10, BiomeJitterSeedsTest::exact);
        int retained = cache.retainedBytes();
        assertTrue(retained <= 32 << 10);
        for (int i = 0; i < 4096; i++) {
            int x = i * 17 - 32_768, y = i * -19, z = i * 29 + 65_536;
            assertEquals(exact(context, i, x, y, z), cache.seed(context, i, x, y, z));
        }
        assertEquals(retained, cache.retainedBytes());
        assertThrows(IllegalArgumentException.class, () -> new BiomeJitterSeeds.WorkerCache(540, BiomeJitterSeedsTest::exact));
    }

    @Test void neighboringSurfaceQueriesReuseTheirExactCellSeedsAcrossTheZeroYChart() {
        var sampling = new WorldgenSampling(71);
        var huge = ExactInteger.parse("2^(10^100)");
        var context = sampling.logical.context(new FrameState(
                new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), ExactInteger.ZERO));
        var calls = new AtomicInteger();
        var cache = new BiomeJitterSeeds.WorkerCache(32 << 10, (c, seed, x, y, z) -> {
            calls.incrementAndGet();
            return exact(c, seed, x, y, z);
        });
        // Sweep a chunk-width footprint across the zero planes. Every lookup must
        // read the same seed in either Y mode because the two origins coincide.
        var cells = new java.util.HashSet<BlockPos>();
        Runnable sweep = () -> {
            for (int x = -8; x < 8; x++) for (int z = -8; z < 8; z++)
                for (int y = 47; y >= -48; y--) {
                    int bx = (x - 2) >> 2, by = (y - 2) >> 2, bz = (z - 2) >> 2;
                    for (int i = 0; i < 8; i++)
                        cells.add(new BlockPos(bx + (i >> 2), by + ((i >> 1) & 1), bz + (i & 1)));
                    cache.closest(context, 71, x - 2, y - 2, z - 2);
                }
        };
        sweep.run();
        int physical = calls.get();
        context.withCanonicalY(() -> { sweep.run(); return null; });
        System.out.println("Surface seed derivations: " + physical + " then " + (calls.get() - physical)
                + " more for " + cells.size() + " possible distinct corners");
        assertTrue(physical <= cells.size());
        assertEquals(physical, calls.get());
        assertTrue(cache.retainedBytes() <= 32 << 10);
    }

    @Test void wrappedSlotsKeepExactSignedKeysAndSeparateNonzeroYModes() {
        var sampling = new WorldgenSampling(71);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE).movedPages(-3));
        var cache = new BiomeJitterSeeds.WorkerCache(32 << 10, BiomeJitterSeedsTest::exact);
        int low = Integer.MIN_VALUE / 4, high = Integer.MAX_VALUE / 4;
        // Equal slots through stride cancellation, mask collisions and integer overflow.
        for (var cell : new int[][]{{0, 0, 0}, {-1, 0, 6}, {6, -1, 0}, {low, low, low},
                {high, high, high}, {high, high, high - 1024}, {high, high, high}}) {
            for (long seed : new long[]{71, -71, 71}) {
                Runnable check = () -> assertEquals(exact(context, seed, cell[0], cell[1], cell[2]),
                        cache.seed(context, seed, cell[0], cell[1], cell[2]));
                check.run();
                context.withCanonicalY(() -> { check.run(); return null; });
                check.run();
            }
        }
    }

    @Test void allFractionalOffsetsKeepTheExactWinnerWithoutDerivingEverySeed() {
        var sampling = new WorldgenSampling(71);
        var huge = ExactInteger.parse("2^(10^100)");
        var calls = new AtomicInteger();
        var cache = new BiomeJitterSeeds.WorkerCache(32 << 10, (c, seed, x, y, z) -> {
            calls.incrementAndGet();
            return exact(c, seed, x, y, z);
        });
        int requests = 0;
        var random = new java.util.Random(38106);
        for (var frame : new FrameState[]{FrameState.zero(WorldgenSampling.SPACE),
                new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), huge).movedPages(-2)}) {
            var context = sampling.logical.context(frame);
            for (int i = 0; i < 1024; i++) {
                int x = random.nextInt(-30000, 30000) * 4 + (i & 3);
                int y = random.nextInt(-500, 500) * 4 + ((i >> 2) & 3);
                int z = random.nextInt(-30000, 30000) * 4 + ((i >> 4) & 3);
                long seed = random.nextLong();
                var position = new BlockPos(x + 2, y + 2, z + 2);
                Runnable check = () -> {
                    int[] expected = referenceCorner(context, seed, position);
                    int corner = cache.closest(context, seed, x, y, z);
                    assertArrayEquals(expected, new int[]{(x >> 2) + (corner >> 2),
                            (y >> 2) + ((corner >> 1) & 1), (z >> 2) + (corner & 1)});
                };
                check.run();
                context.withCanonicalY(() -> { check.run(); return null; });
                requests += 2;
            }
        }
        System.out.println("Biome jitter exact derivations: " + calls.get() + " for " + requests + " queries");
        assertTrue(calls.get() < 7 * requests, "exact corner derivations " + calls.get() + " for " + requests + " queries");
    }

    @Test void equalDistancesPreferTheFirstNativeCornerAndPruningCannotHideOverflow() {
        var sampling = new WorldgenSampling(71);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        // Set X jitter to zero in every cell. At half X the lower and upper X faces tie.
        var cache = new BiomeJitterSeeds.WorkerCache(32 << 10, (c, seed, x, y, z) -> 512L << 24);
        for (int i = 0; i < 64; i++)
            assertEquals(0, cache.closest(context, i, 2, i & 3, (i >> 2) & 3) & 4);
        var plains = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
        var access = new BiomeAccess((x,y,z) -> plains, 71);
        context.run(() -> {
            for (var position : new BlockPos[]{new BlockPos(Integer.MAX_VALUE, 2, 2),
                    new BlockPos(2, Integer.MIN_VALUE, 2), new BlockPos(2, 2, Integer.MAX_VALUE)})
                assertThrows(ArithmeticException.class, () -> access.getBiome(position));
        });
    }

    @Test void installedBiomeAccessSelectsExactLogicalCornersAndRetainsNativeFallback() {
        var sampling = new WorldgenSampling(71);
        var huge = ExactInteger.parse("2^(10^100)");
        var near = FrameState.zero(WorldgenSampling.SPACE);
        var symbolic = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), huge.negate()).movedPages(5);
        var positiveSymbolic = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge, huge.negate()), huge).movedPages(-5);
        var plains = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
        var changedSelections = new AtomicInteger();
        var positions = new BlockPos[]{new BlockPos(-61, -33, -1), new BlockPos(-17, -67, -35), new BlockPos(-3, -2, -1),
                BlockPos.ORIGIN, new BlockPos(13, 77, 29), new BlockPos(255, -127, -257)};
        for (var frame : new FrameState[]{near, near.movedPages(-1), near.movedPages(1), near.movedPages(-3), symbolic, positiveSymbolic}) {
            var context = sampling.logical.context(frame);
            for (long sourceSeed : new long[]{BiomeAccess.hashSeed(sampling.seed), Long.MIN_VALUE}) {
                int[] selected = new int[3];
                var sourceReads = new AtomicInteger();
                var access = new BiomeAccess((x, y, z) -> {
                    selected[0] = x; selected[1] = y; selected[2] = z; sourceReads.incrementAndGet();
                    return plains;
                }, sourceSeed);
                for (var pos : positions) {
                    int[] nativeCorner = referenceCorner(null, sourceSeed, pos);
                    sourceReads.set(0);
                    access.getBiome(pos);
                    assertEquals(1, sourceReads.get(), "native Voronoi selection reads exactly its selected source cell");
                    assertArrayEquals(nativeCorner, selected, "ordinary vanilla biome access must keep the native corner");
                    context.call(() -> {
                        int[] logical = referenceCorner(context, sourceSeed, pos);
                        access.getBiome(pos);
                        assertArrayEquals(logical, selected, "installed hook must select the exact captured logical corner at " + pos);
                        if (!Arrays.equals(nativeCorner, logical)) changedSelections.incrementAndGet();
                        context.withCanonicalY(() -> {
                            int[] canonical = referenceCorner(context, sourceSeed, pos);
                            access.getBiome(pos);
                            assertArrayEquals(canonical, selected, "installed hook must honor canonical source Y");
                            return null;
                        });
                        access.getBiome(pos);
                        assertArrayEquals(logical, selected, "canonical source scope must restore the physical chart");
                        return null;
                    });
                    assertNull(GenerationContext.current());
                    access.getBiome(pos);
                    assertArrayEquals(nativeCorner, selected, "leaving logical generation must restore native fallback");
                }
            }
        }
        assertTrue(changedSelections.get() > 0, "fixture must distinguish the logical hook from an unmodified vanilla corner selector");
    }

    @Test void installedCompactBiomeAccessMatchesEveryUncachedCornerAfterEviction() {
        var sampling = new WorldgenSampling(71);
        var space = WorldgenSampling.SPACE;
        var identity = CoordinateIdentity.COMPACT_NUMERIC;
        var generator = new LogicalChunkGenerator(sampling.biomes, sampling.settings,
                sampling.logical.logicalDimension(), "", false, identity, false, false, false);
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var n = ExactInteger.parse("10^(10^100)");
        var frame = new FrameState(new SimulationOrigin(space, n.shiftRight(17), n.negate().shiftRight(17)),
                n.negate().shiftRight(11), 3);
        var context = generator.context(frame);
        var atlas = new GenerationAtlas(sampling.seed, space, LogicalChunkGenerator.ATLAS_SEED_VERSION, identity);
        BiomeJitterSeeds.SeedSource direct = (ignored, source, x, y, z) ->
                atlas.seed(frame.origin(), frame.verticalOrigin(), source, 0x42494f4d4546555aL, x * 4, y * 4, z * 4);
        long seed = BiomeAccess.hashSeed(sampling.seed);
        var points = new BlockPos[1024];
        var expected = new int[points.length][];
        for (int i = 0; i < points.length; i++) {
            points[i] = new BlockPos(i * 4 + (i & 3), i * 4 - 2048 + (i >> 2 & 3), -4 * i + (i >> 4 & 3));
            expected[i] = referenceCorner(context, seed, points[i], direct);
        }
        var observed = new int[points.length][3];
        var count = new int[1];
        var plains = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
        var access = new BiomeAccess((x, y, z) -> {
            int[] selected = observed[count[0]++];
            selected[0] = x; selected[1] = y; selected[2] = z;
            return plains;
        }, seed);
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        context.run(() -> {
            for (int pass = 0; pass < 3; pass++) {
                count[0] = 0;
                long initial = bean.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                for (var point : points) access.getBiome(point);
                long elapsed = System.nanoTime() - start;
                long bytes = bean.getCurrentThreadAllocatedBytes() - initial;
                System.out.println("UNBOUND_BIOME_FIELDS requests=1024 bytes=" + bytes + " nanos=" + elapsed);
                assertEquals(points.length, count[0]);
                for (int i = 0; i < points.length; i++) assertArrayEquals(expected[i], observed[i]);
                if (pass == 2) assertTrue(bytes < 8L * 1024 * 1024, "allocated " + bytes);
            }
        });
    }

    @Test void privateStorageRetainsItsGenerationContextWhileNativeGeneratorsRejectForeignScopes() {
        var sampling = new WorldgenSampling(71);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE).movedPages(-1));
        BiomeAccess.Storage unknown = (x, y, z) -> sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
        assertNull(RuntimeBiomeAccess.context(unknown));
        context.call(() -> {
            assertSame(context, RuntimeBiomeAccess.context(unknown), "private generation lambdas keep the accepted captured frame");
            assertSame(context, RuntimeBiomeAccess.forGenerator(sampling.logical));
            assertNull(RuntimeBiomeAccess.forGenerator(sampling.vanilla), "a native world must never borrow an unrelated logical frame");
            context.withCanonicalY(() -> {
                assertSame(context, RuntimeBiomeAccess.context(unknown));
                assertSame(context, RuntimeBiomeAccess.forGenerator(sampling.logical));
                assertTrue(context.canonicalY());
                return null;
            });
            assertFalse(context.canonicalY());
            return null;
        });
        assertNull(RuntimeBiomeAccess.context(unknown));
        assertNull(GenerationContext.current());
    }

    /** Native getBiome's eight-corner choice with the accepted logical seed substitution and sum order. */
    private static int[] referenceCorner(GenerationContext context, long sourceSeed, BlockPos pos) {
        return referenceCorner(context, sourceSeed, pos, BiomeJitterSeedsTest::exact);
    }

    private static int[] referenceCorner(GenerationContext context, long sourceSeed, BlockPos pos,
                                         BiomeJitterSeeds.SeedSource seeds) {
        int x = pos.getX() - 2, y = pos.getY() - 2, z = pos.getZ() - 2;
        int bx = x >> 2, by = y >> 2, bz = z >> 2;
        double dx = (x & 3) / 4.0, dy = (y & 3) / 4.0, dz = (z & 3) / 4.0;
        double closest = Double.POSITIVE_INFINITY;
        int[] winner = null;
        for (int corner = 0; corner < 8; corner++) {
            int ox = (corner & 4) == 0 ? 0 : 1, oy = (corner & 2) == 0 ? 0 : 1, oz = (corner & 1) == 0 ? 0 : 1;
            int cx = bx + ox, cy = by + oy, cz = bz + oz;
            long mixed;
            if (context == null) {
                mixed = sourceSeed;
                for (int coordinate : new int[]{cx, cy, cz, cx, cy, cz}) mixed = SeedMixer.mixSeed(mixed, coordinate);
            } else mixed = seeds.seed(context, sourceSeed, cx, cy, cz);
            double a = fuzz(mixed);
            mixed = SeedMixer.mixSeed(mixed, sourceSeed);
            double b = fuzz(mixed);
            mixed = SeedMixer.mixSeed(mixed, sourceSeed);
            double c = fuzz(mixed);
            double px = dx - ox + a, py = dy - oy + b, pz = dz - oz + c;
            double distance = context == null ? pz * pz + py * py + px * px : px * px + py * py + pz * pz;
            if (closest > distance) { closest = distance; winner = new int[]{cx, cy, cz}; }
        }
        return winner;
    }

    private static void assertExact(GenerationContext context, long sourceSeed, int[] cell) {
        long a = exact(context, sourceSeed, cell[0], cell[1], cell[2]);
        assertEquals(a, BiomeJitterSeeds.seed(context, sourceSeed, cell[0], cell[1], cell[2]));
        double ax = fuzz(a);
        long b = SeedMixer.mixSeed(a, sourceSeed);
        double by = fuzz(b);
        long c = SeedMixer.mixSeed(b, sourceSeed);
        double cz = fuzz(c);
        double dx = -.75, dy = .25, dz = .5;
        double expected = (dx + ax) * (dx + ax) + (dy + by) * (dy + by) + (dz + cz) * (dz + cz);
        assertEquals(Double.doubleToLongBits(expected), Double.doubleToLongBits(
                BiomeJitterSeeds.distance(context, sourceSeed, cell[0], cell[1], cell[2], dx, dy, dz)));
    }

    private static double fuzz(long seed) {
        return ((double)Math.floorMod(seed >> 24, 1024) / 1024.0 - 0.5) * 0.9;
    }
}
