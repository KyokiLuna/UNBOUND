package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.util.concurrent.atomic.AtomicInteger;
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
