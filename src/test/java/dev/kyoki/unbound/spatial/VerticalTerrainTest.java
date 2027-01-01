package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VerticalTerrainTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void neighboringColumnsReuseTheCapturedCornerSeeds() {
        if (!(java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean)
                || !bean.isThreadAllocatedMemoryEnabled()) return;
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var atlas = new GenerationAtlas(34157L, SPACE, 1);
        var huge = BigInteger.TEN.pow(30);
        var frame = terrain.frameMapping(atlas.address(huge, huge.negate(), huge));
        for (int i = 0; i < 128; i++) frame.map(i, -i, i).sample(0, 0, 0);
        long thread = Thread.currentThread().getId();
        long start = bean.getThreadAllocatedBytes(thread);
        double sum = 0;
        for (int i = 0; i < 1024; i++)
            sum += frame.map(i, -i, i).sample(0, 0, 0).material();
        long bytes = bean.getThreadAllocatedBytes(thread) - start;
        assertTrue(Double.isFinite(sum));
        // A fresh local sampler and the three blend axes fit without hashing eight tiles again.
        assertTrue(bytes < 1024L * 1024, "bytes per mapped sample: " + bytes / 1024);
    }

    @Test void mixedSeamsAllocateOnlyReturnedSamplesAfterSeedWarmup() {
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled(), "mixed seam budget requires allocation counters");
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var atlas = new GenerationAtlas(34157L, SPACE, 1);
        var field = terrain.frameMapping(atlas.address(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO)).map(0, 0, 0);
        double expected = mixedSeams(field);
        assertTrue(Double.isFinite(expected) && expected != 0);
        long thread = Thread.currentThread().getId();
        long start = bean.getThreadAllocatedBytes(thread);
        double actual = mixedSeams(field);
        long bytes = bean.getThreadAllocatedBytes(thread) - start;
        assertTrue(start >= 0 && bytes >= 0, "missing or invalid mixed seam allocation sample");
        assertEquals(expected, actual);
        // One Sample and one Climate per point, with room for JVM bookkeeping.
        System.out.println("UNBOUND_MIXED_SEAM_BYTES " + bytes);
        assertTrue(bytes < 4096L * 96, "bytes per point: " + bytes / 4096);
    }

    private static double mixedSeams(VerticalTerrain.Context field) {
        double sum = 0;
        for (int x = -2048; x < 2048; x++) {
            int y = 8192 + x, z = 8192 - x;
            var sample = field.sample(x, y, z);
            var climate = field.netherClimate(x, y, z);
            sum += sample.undergroundDensity() + field.material(x, y, z) + climate.humidity();
        }
        return sum;
    }

    @Test void signedSeamsMatchAnIndependentTwoTileBlendAtEveryBlock() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var zero = ExactInteger.ZERO;
        var field = terrain.at(zero, zero, zero);
        int tile = VerticalTerrain.TILE_BLOCKS;
        for (int axis = 0; axis < 3; axis++) {
            var index = new ExactInteger[]{zero, zero, zero};
            index[axis] = ExactInteger.of(-1);
            long lower = materialSeed(index);
            index[axis] = zero;
            long upper = materialSeed(index);
            int[] point = {4096, 8192, 12288};
            for (int d = -2048; d <= 2048; d++) {
                point[axis] = tile + d;
                double a = VerticalTerrain.noise(lower, point[0], point[1], point[2], 128);
                point[axis] = d;
                double b = VerticalTerrain.noise(upper, point[0], point[1], point[2], 128);
                double w = VerticalTerrain.smooth((d + 2048) / 4096.0);
                double expected = ((1 - w) * a + w * b) * (1 / Math.sqrt((1 - w) * (1 - w) + w * w));
                assertEquals(Double.doubleToRawLongBits(expected),
                        Double.doubleToRawLongBits(field.material(point[0], point[1], point[2])));
            }
        }
    }

    private static long materialSeed(ExactInteger[] index) {
        return GenerationSeed.hash("unbound-vertical-terrain-v1", 34157L, SPACE, 1, index) ^ 0x781a826fdc41c4efL;
    }

    @Test void simultaneousMappedColumnsMatchPrivateSeedsAcrossAndBeyondNeighborTiles() throws Exception {
        int tile = VerticalTerrain.TILE_BLOCKS;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            for (var identity : CoordinateIdentity.values()) {
                var terrain = new VerticalTerrain(-127L, SPACE, 2, identity);
                var atlas = new GenerationAtlas(-127L, SPACE, 2, identity);
                var huge = ExactInteger.parse("2^(10^100)");
                var origin = new SimulationOrigin(SPACE, huge.negate(), huge);
                var vertical = new VerticalOrigin(huge.negate());
                var frame = terrain.frameMapping(atlas.map(origin, vertical, 0, 0).address());
                var ready = new java.util.concurrent.CyclicBarrier(4);
                var tasks = new java.util.ArrayList<java.util.concurrent.Future<?>>();
                for (int worker = 0; worker < 4; worker++) tasks.add(pool.submit(() -> {
                    ready.await();
                    for (int x : new int[]{-1, 0, 1, -2, 2}) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
                        var shared = frame.map(x * tile, y * tile, z * tile);
                        var own = terrain.map(origin, vertical, x * tile, y * tile, z * tile);
                        for (int d : new int[]{0, 8, -8, 2 * tile, -2 * tile, 0}) {
                            assertEquals(own.sample(d, -d, d), shared.sample(d, -d, d));
                            assertEquals(own.material(-d, d, d), shared.material(-d, d, d));
                        }
                        var a = own.grid(0, 5);
                        var b = shared.grid(0, 5);
                        for (int j = 0; j < a.seedCount(); j++) assertEquals(a.seed(j), b.seed(j));
                    }
                    return null;
                }));
                for (var task : tasks) task.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void octaveInterpolationMatchesFloorArithmeticInEveryResidueAndAcrossNegativeTiles() {
        var random = new java.util.Random(1478);
        for (int scale : new int[]{2, 15, 32, 37, 64, 128, 256, 512}) {
            for (int i = -scale; i < 3 * scale; i++) {
                int x = i, y = Integer.MIN_VALUE + i, z = Integer.MAX_VALUE - i;
                if (i >= scale) {
                    x = random.nextInt();
                    y = random.nextInt();
                    z = random.nextInt();
                }
                long seed = random.nextLong();
                int ix = Math.floorDiv(x, scale), iy = Math.floorDiv(y, scale), iz = Math.floorDiv(z, scale);
                double fx = VerticalTerrain.smooth(Math.floorMod(x, scale) / (double)scale);
                double fy = VerticalTerrain.smooth(Math.floorMod(y, scale) / (double)scale);
                double fz = VerticalTerrain.smooth(Math.floorMod(z, scale) / (double)scale);
                // Scale one samples the exact lattice value at an integer corner.
                double[] v = new double[4];
                for (int corner = 0; corner < 4; corner++) {
                    int cy = iy + (corner & 1), cz = iz + (corner >>> 1);
                    double left = VerticalTerrain.noise(seed, ix, cy, cz, 1);
                    double right = VerticalTerrain.noise(seed, ix + 1, cy, cz, 1);
                    v[corner] = left + fx * (right - left);
                }
                double north = v[0] + fy * (v[1] - v[0]);
                double south = v[2] + fy * (v[3] - v[2]);
                assertEquals(Double.doubleToRawLongBits(north + fz * (south - north)),
                        Double.doubleToRawLongBits(VerticalTerrain.noise(seed, x, y, z, scale)));
            }
        }
    }

    @Test void profilesSelectRealInfiniteTerrainWithoutNarrowingLogicalY() {
        BigInteger huge = BigInteger.TEN.pow(100);
        assertTrue(VerticalTerrain.Profile.OVERWORLD.extendsAt(huge.negate()));
        assertFalse(VerticalTerrain.Profile.OVERWORLD.extendsAt(huge));
        assertTrue(VerticalTerrain.Profile.AMPLIFIED.extendsAt(huge));
        assertTrue(VerticalTerrain.Profile.NETHER.extendsAt(huge));
        assertTrue(VerticalTerrain.Profile.NETHER.extendsAt(huge.negate()));
        assertFalse(VerticalTerrain.Profile.END.extendsAt(huge));
        assertFalse(VerticalTerrain.Profile.END.extendsAt(huge.negate()));
        assertFalse(VerticalTerrain.Profile.OVERWORLD.extendsAt(BigInteger.valueOf(-64)));
        assertTrue(VerticalTerrain.Profile.OVERWORLD.extendsAt(BigInteger.valueOf(-65)));
    }

    @Test void independentChartsAgreeAtIdenticalLogicalPositionsIncludingTileCorners() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        BigInteger huge = BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(VerticalTerrain.TILE_BLOCKS));
        for (int sign : new int[]{-1, 1}) {
            BigInteger base = huge.multiply(BigInteger.valueOf(sign));
            var a = terrain.at(base.subtract(BigInteger.valueOf(10)), base, base.add(BigInteger.valueOf(31)));
            var b = terrain.at(base.add(BigInteger.valueOf(2000)), base.subtract(BigInteger.valueOf(2048)), base.subtract(BigInteger.valueOf(2000)));
            for (int y : new int[]{-2049, -2048, -1, 0, 1, 2047, 2048}) {
                var expected = a.sample(10, y, -31);
                var actual = b.sample(-2000, y + 2048, 2000);
                assertEquals(expected, actual, "chart translation at " + sign + ":" + y);
            }
        }
    }

    @Test void capturedAtlasMatchesAbsoluteMappingThroughSymbolicTileCrossings() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var atlas = new GenerationAtlas(34157L, SPACE, 1);
        var huge = ExactInteger.parse("2^(10^100)");
        int sector = FrameConstants.SECTOR_BLOCKS;
        for (int sign : new int[]{-1, 1}) {
            var a = sign < 0 ? huge.negate() : huge;
            var origin = new SimulationOrigin(SPACE, a, a.negate().subtract(ExactInteger.ONE));
            var vertical = new VerticalOrigin(a);
            var captured = terrain.frameMapping(atlas.map(origin, vertical, 0, 0).address());
            for (int[] offsets : new int[][]{{0, 0, sector - 8}, {-8, -8, sector}, {-16, 8, sector + 8}}) {
                var absolute = terrain.map(origin, vertical, offsets[0], offsets[1], offsets[2]);
                var local = captured.map(offsets[0], offsets[1], offsets[2]);
                assertEquals(absolute.sample(0, 0, 0), local.sample(0, 0, 0));
                assertEquals(absolute.sample(12, 15, -8), local.sample(12, 15, -8));
                var aGrid = absolute.grid(0, 4);
                var bGrid = local.grid(0, 4);
                assertEquals(aGrid.x(), bGrid.x());
                assertEquals(aGrid.y(), bGrid.y());
                assertEquals(aGrid.z(), bGrid.z());
                assertEquals(aGrid.points(), bGrid.points());
                assertEquals(aGrid.seedCount(), bGrid.seedCount());
                for (int j = 0; j < aGrid.seedCount(); j++) assertEquals(aGrid.seed(j), bGrid.seed(j));
            }
        }
    }

    @Test void independentNetherClimateAxesAgreeAcrossSignedTilesAndTranslatedQuartOrigins() {
        var space = new SpaceId("unbound:the_nether");
        var huge = ExactInteger.parse("2^(10^100)");
        int tile = VerticalTerrain.TILE_BLOCKS;
        int checked = 0;
        for (var identity : CoordinateIdentity.values()) {
            var terrain = new VerticalTerrain(34157L, space, 1, identity);
            var atlas = new GenerationAtlas(34157L, space, 1, identity);
            for (var corner : new ExactInteger[]{ExactInteger.ZERO, huge, huge.negate()}) {
                var origin = new SimulationOrigin(space, corner.negate(), corner);
                var vertical = new VerticalOrigin(corner);
                var mapped = terrain.frameMapping(atlas.map(origin, vertical, 0, 0).address());
                var field = mapped.map(-16, -152, 32);
                var unique = new java.util.HashSet<VerticalTerrain.Climate>();
                for (int x : new int[]{-tile, -2048, -4, 0, 2048, tile / 2}) {
                    for (int y : new int[]{-tile, -132, -4, 0, 128, 2048, tile / 2}) {
                        for (int z : new int[]{-4, 0, 2048, tile / 2}) {
                            var climate = field.netherClimate(x + 16, y + 152, z - 32);
                            assertEquals(terrain.map(origin, vertical, x, y, z).netherClimate(0, 0, 0), climate);
                            assertTrue(Float.isFinite(climate.temperature()) && Float.isFinite(climate.humidity()));
                            unique.add(climate);
                            checked++;
                        }
                    }
                }
                assertTrue(unique.size() > 150);
                assertTrue(unique.stream().anyMatch(c -> c.temperature() > 0 && c.humidity() < 0));
                assertTrue(unique.stream().anyMatch(c -> c.temperature() < 0 && c.humidity() > 0));
            }
        }
        System.out.println("UNBOUND_CLIMATE_TRANSLATIONS " + checked);
    }

    @Test void materialOnlySamplingKeepsCombinedBitsAtInteriorAndSignedSymbolicSeams() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var huge = ExactInteger.parse("2^(10^100)");
        int tile = VerticalTerrain.TILE_BLOCKS;
        var interior = terrain.at(ExactInteger.of(tile / 2), ExactInteger.of(-tile / 2), ExactInteger.of(3L * tile / 2));
        for (int i : new int[]{-8, 0, 8})
            assertEquals(Double.doubleToRawLongBits(interior.sample(i, -i, i).material()),
                    Double.doubleToRawLongBits(interior.material(i, -i, i)));
        for (var corner : new ExactInteger[]{ExactInteger.ZERO, huge, huge.negate()}) {
            var combined = terrain.at(corner, corner.negate(), corner.subtract(ExactInteger.ONE));
            var material = terrain.at(corner, corner.negate(), corner.subtract(ExactInteger.ONE));
            for (int x : new int[]{-2049, -2048, -1, 0, 1, 2047, 2048, 2049})
                for (int y : new int[]{-2049, -8, 0, 8, 2049})
                    for (int z : new int[]{-2049, -1, 0, 1, 2049})
                        assertEquals(Double.doubleToRawLongBits(combined.sample(x, y, z).material()),
                                Double.doubleToRawLongBits(material.material(x, y, z)));
        }
    }

    @Test void yIdentityDoesNotFoldIntoRepeatingNativeSlabs() {
        var terrain = new VerticalTerrain(123, SPACE, 1);
        var a = terrain.at(BigInteger.ZERO, BigInteger.TEN.pow(100).negate(), BigInteger.ZERO);
        var b = terrain.at(BigInteger.ZERO, BigInteger.TEN.pow(100).negate().subtract(BigInteger.valueOf(2048)), BigInteger.ZERO);
        assertNotEquals(a.sample(0, 0, 0), b.sample(0, 0, 0));
        int solid = 0, air = 0;
        for (int y = 0; y < 4096; y += 8) {
            if (a.sample(177, y, -63).undergroundDensity() > 0) solid++; else air++;
        }
        assertTrue(solid > 0 && air > 0, "underground has both rock and caves");
    }

    @Test void unboundedStratumSelectsOnlyBoundedWindowEndpoints() {
        BigInteger huge = BigInteger.TEN.pow(100);
        assertEquals(new Stratum.PhysicalBand(-2032, 2032), Stratum.ALL.physicalBand(huge, -2032, 2032).orElseThrow());
        var lower = new Stratum.Below(BigInteger.valueOf(320));
        assertEquals(new Stratum.PhysicalBand(-2032, 2032), lower.physicalBand(huge.negate(), -2032, 2032).orElseThrow());
        assertTrue(lower.physicalBand(huge, -2032, 2032).isEmpty());
    }
}
