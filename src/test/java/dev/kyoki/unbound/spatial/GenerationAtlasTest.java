package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.Executors;
import java.util.concurrent.Callable;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenerationAtlasTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final BigInteger TILE = BigInteger.valueOf(1 << 20);
    private static final BigInteger SECTOR = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS);

    @Test void zeroOriginPositionSeedsRetainSignedFramingWithoutAllocatingThreeExactAxes() throws Exception {
        for (var identity : new CoordinateIdentity[]{CoordinateIdentity.LEGACY, CoordinateIdentity.COMPACT_NUMERIC}) {
            var atlas = new GenerationAtlas(731, SPACE, 2, identity);
            var positions = atlas.positionSeeds(SimulationOrigin.zero(SPACE), ExactInteger.ZERO);
            for (int v : new int[]{Integer.MIN_VALUE,-8388609,-8388608,-32769,-32768,-129,-128,-1,0,1,127,128,32767,32768,8388607,8388608,Integer.MAX_VALUE}) {
                var xyz = new ExactInteger[]{ExactInteger.of(v), ExactInteger.of(~v), ExactInteger.of(v >> 8)};
                assertEquals(canonicalPositionSeedReference(731, -31, 82, xyz), positions.seed(-31, 82, v, ~v, v >> 8));
            }
            var bean = java.lang.management.ManagementFactory.getThreadMXBean();
            if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemoryEnabled()) continue;
            long thread = Thread.currentThread().getId();
            long expected = 0, actual = 0;
            for (int i = 0; i < 8192; i++) expected ^= positions.seed(i, -91, 256000+i, -1024-i, 256000-i);
            long start = allocation.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 8192; i++) actual ^= positions.seed(i, -91, 256000+i, -1024-i, 256000-i);
            long bytes = allocation.getThreadAllocatedBytes(thread) - start;
            assertEquals(expected, actual);
            assertTrue(bytes < 8192L * 128, "bytes per zero-origin position " + bytes / 8192);
        }
    }

    @Test void capturedDenseFieldsMatchSignedCarriesAndTransitionsToPagedIdentity() throws Exception {
        for (var identity : CoordinateIdentity.values()) {
            var stream = new GenerationSeed.Positions(731, SPACE, 2, identity);
            var zero = stream.new Axis(ExactInteger.ZERO);
            for (int bits : new int[]{0, 7, 8, 15, 16, 23, 24, 31, 32, 63, 64, 800, 4094, 4095, 4096}) {
                var power = BigInteger.ONE.shiftLeft(bits);
                for (var base : List.of(power.subtract(BigInteger.ONE), power)) {
                    var x = stream.new Axis(ExactInteger.of(base));
                    var y = stream.new Axis(ExactInteger.of(base.negate()));
                    for (int delta : new int[]{Integer.MIN_VALUE, -256, -129, -1, 0, 1, 127, 256, Integer.MAX_VALUE}) {
                        var a = ExactInteger.of(base.add(BigInteger.valueOf(delta)));
                        var b = ExactInteger.of(BigInteger.valueOf(~delta).subtract(base));
                        var c = ExactInteger.of(delta);
                        long expected = a.isDense() && b.isDense()
                                ? canonicalPositionSeedReference(731, 42, -91, new ExactInteger[]{a, b, c})
                                : stream.hash(42, -91, a, b, c);
                        assertEquals(expected, stream.hashAt(42, -91, x, delta, y, ~delta, zero, delta));
                    }
                }
            }
        }
    }

    @Test void denseFrameDoesNotAllocateThreeAdjustedAddressesPerSeed() {
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemoryEnabled()) return;
        var sector = ExactInteger.of(BigInteger.ONE.shiftLeft(800));
        var origin = new SimulationOrigin(SPACE, sector, sector.negate());
        var positions = new GenerationAtlas(731, SPACE, 2).positionSeeds(origin, ExactInteger.of(-5));
        long thread = Thread.currentThread().getId();
        long expected = 0, actual = 0;
        for (int i = 0; i < 8192; i++) expected ^= positions.seed(i, -91, i, -i, ~i);
        long start = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 8192; i++) actual ^= positions.seed(i, -91, i, -i, ~i);
        long bytes = allocation.getThreadAllocatedBytes(thread) - start;
        assertEquals(expected, actual);
        assertTrue(bytes < 8192L * 32, "bytes per dense position " + bytes / 8192);
    }

    @Test void negativeCoordinatesUseFloorTilesAndExactRemainders() {
        var a = new GenerationAtlas(7, SPACE, 2);
        var p = a.address(BigInteger.valueOf(-1), TILE.negate(), BigInteger.TEN);
        assertEquals(BigInteger.ONE.negate(), p.tileX().toBigIntegerExact());
        assertEquals(BigInteger.ONE.negate(), p.tileZ().toBigIntegerExact());
        assertEquals((1 << 20) - 1, p.localX());
        assertEquals(0, p.localZ());
        assertEquals(BigInteger.valueOf(-1), p.logicalX().toBigIntegerExact());
        assertEquals(TILE.negate(), p.logicalZ().toBigIntegerExact());
        assertEquals(BigInteger.TEN, p.ySector().toBigIntegerExact());
    }

    @Test void hugeAddressAndSamplesAreIndependentOfFrame() {
        var a = new GenerationAtlas(123, SPACE, 4);
        BigInteger huge = BigInteger.TEN.pow(100).negate();
        var f1 = new SimulationOrigin(SPACE, huge, huge.negate());
        var f2 = new SimulationOrigin(SPACE, huge.add(BigInteger.ONE), huge.negate().subtract(BigInteger.TWO));
        var c1 = a.map(f1, BigInteger.TEN, 2047, -2048);
        var c2 = a.map(f2, BigInteger.TEN, 2047 - FrameConstants.SECTOR_BLOCKS, -2048 + 2 * FrameConstants.SECTOR_BLOCKS);
        assertEquals(c1.address(), c2.address());
        assertEquals(huge.multiply(SECTOR).add(BigInteger.valueOf(2047)), c1.address().logicalX().toBigIntegerExact());
        for (int delta : new int[]{-4097, -16, 0, 1, 4097})
            assertEquals(c1.samples(delta, -delta), c2.samples(delta, -delta));
    }

    @Test void domainsUseStableDimensionAndVersionSensitiveSeeds() {
        var a = new GenerationAtlas(7, SPACE, 1);
        // Independently calculated with Python hashlib + struct: length-framed UTF-8, signed big-endian integers, SHA-256's first 8 bytes.
        assertEquals(-5187834265201532765L, a.tileSeed(BigInteger.ONE, BigInteger.valueOf(-2)));
        var b = new GenerationAtlas(7, SPACE, 1);
        var f = SimulationOrigin.zero(SPACE);
        var samples = a.map(f, BigInteger.ZERO, 10000, 10000).samples(0, 0);
        assertEquals(samples, b.map(f, BigInteger.ZERO, 10000, 10000).samples(0, 0));
        assertNotEquals(samples, new GenerationAtlas(8, SPACE, 1).map(f, BigInteger.ZERO, 10000, 10000).samples(0, 0));
        assertNotEquals(samples, new GenerationAtlas(7, SPACE, 2).map(f, BigInteger.ZERO, 10000, 10000).samples(0, 0));
        SpaceId other = new SpaceId("unbound:other");
        assertNotEquals(samples, new GenerationAtlas(7, other, 1).map(SimulationOrigin.zero(other), BigInteger.ZERO, 10000, 10000).samples(0, 0));
        assertThrows(IllegalArgumentException.class, () -> a.map(SimulationOrigin.zero(other), BigInteger.ZERO, 0, 0));
    }

    @Test void blendWeightsPartitionUnityAndMatchAtTileSeams() {
        var a = new GenerationAtlas(99, SPACE, 2);
        var f = SimulationOrigin.zero(SPACE);
        for (int x : new int[]{-2049, -2048, -2047, -1, 0, 1, 2047, 2048, 2049}) {
            for (int z : new int[]{-2048, -1, 0, 2048}) {
                List<GenerationAtlas.Sample> samples = a.map(f, BigInteger.ZERO, x, z).samples(0, 0);
                assertTrue(samples.size() >= 1 && samples.size() <= 4);
                assertEquals(1.0, samples.stream().mapToDouble(GenerationAtlas.Sample::weight).sum(), 1e-14);
                for (var s : samples) {
                    assertTrue(s.weight() > 0 && s.weight() <= 1);
                    assertTrue(s.sampleX() >= -2048 && s.sampleX() < (1 << 20) + 2048);
                    assertTrue(s.sampleZ() >= -2048 && s.sampleZ() < (1 << 20) + 2048);
                }
            }
        }
        var context = a.map(f, BigInteger.ZERO, -1, 0);
        assertEquals(a.map(f, BigInteger.ZERO, 0, 0).samples(0, 0), context.samples(1, 0));
        assertEquals(4, a.map(f, BigInteger.ZERO, 0, 0).samples(0, 0).size());
        assertEquals(1, a.map(f, BigInteger.ZERO, 10000, 10000).samples(0, 0).size());
    }

    @Test void coordinateSeedsAreFrameIndependentIncludingVerticalSlices() {
        var a = new GenerationAtlas(5, SPACE, 2);
        var f1 = new SimulationOrigin(SPACE, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var f2 = f1.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        long first = a.seed(f1, BigInteger.ZERO, 17, 91, 123, 10, -5);
        assertEquals(first, a.seed(f2, BigInteger.ONE, 17, 91,
                123 - FrameConstants.SECTOR_BLOCKS, 10 - FrameConstants.Y_SECTOR_BLOCKS, -5 + FrameConstants.SECTOR_BLOCKS));
        assertNotEquals(first, a.seed(f1, BigInteger.ZERO, 17, 92, 123, 10, -5));
    }

    @Test void capturedPositionSeedsMatchTheDirectDensePathAcrossFramesAndAllIntOffsets() {
        var atlas = new GenerationAtlas(731, SPACE, 2);
        BigInteger far = BigInteger.TEN.pow(100);
        var origin = new SimulationOrigin(SPACE, far, far.negate());
        var moved = origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        for (int slab : new int[]{-1, 0, 1}) {
            var ySector = ExactInteger.of(slab);
            var captured = atlas.positionSeeds(origin, ySector);
            var translated = atlas.positionSeeds(moved, ySector.add(ExactInteger.ONE));
            for (int offset : new int[]{Integer.MIN_VALUE, -2048, -1, 0, 1, 2031, Integer.MAX_VALUE}) {
                assertEquals(atlas.seed(origin, ySector, Long.MIN_VALUE, Long.MAX_VALUE, offset, offset, offset),
                        captured.seed(Long.MIN_VALUE, Long.MAX_VALUE, offset, offset, offset));
            }
            long expected = atlas.seed(origin, ySector, 17, -91, 123, -37, -5);
            assertEquals(expected, captured.seed(17, -91, 123, -37, -5));
            assertEquals(expected, translated.seed(17, -91, 123 - FrameConstants.SECTOR_BLOCKS,
                    -37 - FrameConstants.Y_SECTOR_BLOCKS, -5 + FrameConstants.SECTOR_BLOCKS));
            assertEquals(atlas.seed(moved, ySector.add(ExactInteger.ONE), -17, 92, -3, 7, 11),
                    translated.seed(-17, 92, -3, 7, 11));
        }
        assertThrows(IllegalArgumentException.class, () -> atlas.positionSeeds(
                SimulationOrigin.zero(new SpaceId("unbound:other")), ExactInteger.ZERO));
    }

    @Test void capturedPositionSeedFieldBatchesKeepIndependentCanonicalBytesAcrossWorkers() throws Exception {
        var positions = new GenerationSeed.Positions(731, SPACE, 2);
        // Independent Python hashlib/struct goldens, preserving signed minimal BigInteger fields.
        assertEquals(-1463207997153481164L, positions.hash(Long.MIN_VALUE, Long.MAX_VALUE, ExactInteger.of(123), ExactInteger.of(-37), ExactInteger.of(-5)));
        assertEquals(-2982787915213805526L, positions.hash(-129, 128, ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ZERO));
        long[] boundaries = {Long.MIN_VALUE, -32769, -32768, -129, -128, -1, 0, 1, 127, 128, 255, 256, 32767, 32768, Long.MAX_VALUE};
        var huge = ExactInteger.parse("2^(10^100)");
        ExactInteger[][] coordinates = {
                {ExactInteger.of(-129), ExactInteger.of(128), ExactInteger.of(BigInteger.TEN.pow(100))},
                {huge.add(ExactInteger.of(37)), huge.negate(), ExactInteger.ZERO}
        };
        var workers = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<Callable<Void>>();
            for (int worker = 0; worker < 4; worker++) tasks.add(() -> {
                for (long sourceSeed : boundaries) for (long salt : boundaries) for (var xyz : coordinates)
                    assertEquals(canonicalPositionSeedReference(731, sourceSeed, salt, xyz),
                            positions.hash(sourceSeed, salt, xyz[0], xyz[1], xyz[2]));
                return null;
            });
            for (var result : workers.invokeAll(tasks)) result.get();
        } finally { workers.shutdownNow(); }
    }

    /** Independent former-stream oracle: DataOutputStream framing and BigInteger signed fields. */
    private static long canonicalPositionSeedReference(long worldSeed, long sourceSeed, long salt, ExactInteger[] xyz) throws Exception {
        var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes);
        byte[] domain = "unbound-position-v1".getBytes(StandardCharsets.UTF_8);
        output.writeInt(domain.length); output.write(domain); output.writeLong(worldSeed); output.writeInt(2);
        byte[] dimension = SPACE.value().getBytes(StandardCharsets.UTF_8);
        output.writeInt(dimension.length); output.write(dimension); output.writeInt(5);
        for (long value : new long[]{sourceSeed, salt}) {
            byte[] encoded = BigInteger.valueOf(value).toByteArray(); output.writeInt(encoded.length); output.write(encoded);
        }
        for (var value : xyz) {
            if (value.isDense()) { byte[] encoded = value.denseBytes(); output.writeInt(encoded.length); output.write(encoded); }
            else { output.writeInt(-1); output.write(value.canonicalDigest()); }
        }
        output.flush();
        return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray())).getLong();
    }

    @Test void sparseAxisCrossingIntoDenseKeepsItsSignedFieldAndPolicyOnEveryHit() {
        var sector = ExactInteger.of(BigInteger.ONE.shiftLeft(4096).divide(SECTOR));
        var base = sector.multiply(ExactInteger.of(SECTOR));
        assertFalse(base.isDense());
        assertTrue(base.subtract(ExactInteger.ONE).isDense());
        for (var identity : CoordinateIdentity.values()) {
            var atlas = new GenerationAtlas(73, SPACE, 2, identity);
            var origin = new SimulationOrigin(SPACE, sector, sector.negate());
            var captured = atlas.positionSeeds(origin, ExactInteger.ONE);
            for (int offset : new int[]{-1, 0, 1, -129, -1, 0, 127, 1, -129}) {
                for (long seed : new long[]{-42, 19, Long.MIN_VALUE}) {
                    long expected = atlas.seed(origin, ExactInteger.ONE, seed, 11, offset, 34, -offset);
                    assertEquals(expected, captured.seed(seed, 11, offset, 34, -offset));
                }
            }
        }
    }

    @Test void simultaneousSeedWorkersShareOnlyTheFramedAxisBytes() throws Exception {
        var atlas = new GenerationAtlas(371, SPACE, 2, CoordinateIdentity.COMPACT_NUMERIC);
        var far = ExactInteger.parse("10^5000");
        var origin = new SimulationOrigin(SPACE, far.negate(), far);
        var captured = atlas.positionSeeds(origin, far);
        var executor = Executors.newFixedThreadPool(3);
        try {
            var checks = new ArrayList<Callable<Boolean>>();
            for (int worker = 0; worker < 3; worker++) {
                int salt = worker;
                checks.add(() -> {
                    for (int i = 0; i < 64; i++) {
                        int x = (i + salt) % 9, y = -i, z = (i + 1) % 13;
                        assertEquals(atlas.seed(origin, far, i, salt, x, y, z), captured.seed(i, salt, x, y, z));
                    }
                    return true;
                });
            }
            for (var check : executor.invokeAll(checks)) assertTrue(check.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test void sparsePositionSeedCachesEvictWithoutRestrictingOffsetsOrChangingTheirSeeds() {
        var atlas = new GenerationAtlas(19, SPACE, 2);
        ExactInteger huge = ExactInteger.pow2(ExactInteger.of(2147483648L));
        var origin = new SimulationOrigin(SPACE, huge, huge.negate());
        var moved = origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var ySector = huge.negate();
        var captured = atlas.positionSeeds(origin, ySector);
        var translated = atlas.positionSeeds(moved, ySector.add(ExactInteger.ONE));
        long first = atlas.seed(origin, ySector, Long.MIN_VALUE, -91, 0, 0, 17);
        // Every axis receives 513 distinct offsets, one more than its bounded LRU holds.
        for (int i = 0; i < 513; i++) {
            long sourceSeed = (i & 1) == 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
            long salt = i - 91L;
            long expected = atlas.seed(origin, ySector, sourceSeed, salt, i, -i, i + 17);
            assertEquals(expected, captured.seed(sourceSeed, salt, i, -i, i + 17));
            assertEquals(expected, translated.seed(sourceSeed, salt, i - FrameConstants.SECTOR_BLOCKS,
                    -i - FrameConstants.Y_SECTOR_BLOCKS, i + 17 + FrameConstants.SECTOR_BLOCKS));
        }
        assertEquals(first, captured.seed(Long.MIN_VALUE, -91, 0, 0, 17));
        assertEquals(first, translated.seed(Long.MIN_VALUE, -91, -FrameConstants.SECTOR_BLOCKS,
                -FrameConstants.Y_SECTOR_BLOCKS, 17 + FrameConstants.SECTOR_BLOCKS));
        assertEquals(atlas.seed(moved, ySector.add(ExactInteger.ONE), 7, 13, -1, 1, -17),
                translated.seed(7, 13, -1, 1, -17));
    }

    @Test void capturedPositionSeedsRetainTheDirectSymbolicIdentityAtRecursiveExponents() {
        var atlas = new GenerationAtlas(71, SPACE, 2);
        ExactInteger huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var origin = new SimulationOrigin(SPACE, huge.add(ExactInteger.of(37)), huge.negate().add(ExactInteger.of(11)));
        var moved = origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        for (int sign : new int[]{-1, 1}) {
            var ySector = huge.multiply(ExactInteger.of(sign));
            var captured = atlas.positionSeeds(origin, ySector);
            var translated = atlas.positionSeeds(moved, ySector.add(ExactInteger.ONE));
            for (int offset : new int[]{-37, 0, 91}) {
                long expected = atlas.seed(origin, ySector, 83, -101, offset, -offset, 17);
                assertEquals(expected, captured.seed(83, -101, offset, -offset, 17));
                assertEquals(expected, translated.seed(83, -101, offset - FrameConstants.SECTOR_BLOCKS,
                        -offset - FrameConstants.Y_SECTOR_BLOCKS, 17 + FrameConstants.SECTOR_BLOCKS));
            }
        }
    }

    @Test void blendHasVanishingFirstAndSecondDerivativesAtBothHaloEnds() {
        var a = new GenerationAtlas(33, SPACE, 1);
        var context = a.map(SimulationOrigin.zero(SPACE), BigInteger.ZERO, 0, 10000);
        long entering = a.tileSeed(BigInteger.ZERO, BigInteger.ZERO);
        long leaving = a.tileSeed(BigInteger.ONE.negate(), BigInteger.ZERO);
        for (int direction : new int[]{-1, 1}) {
            long seed = direction < 0 ? entering : leaving;
            double first = weight(context.samples(direction * 2047, 0), seed);
            double second = weight(context.samples(direction * 2046, 0), seed);
            assertEquals(0, weight(context.samples(direction * 2048, 0), seed));
            // One-block finite differences over the 4096-block transition: a cubic blend fails both bounds.
            assertTrue(first < 1e-9, "endpoint first derivative: " + first);
            assertTrue(Math.abs(second - 2 * first) < 1e-9, "endpoint second derivative: " + (second - 2 * first));
        }
    }

    private static double weight(List<GenerationAtlas.Sample> samples, long seed) {
        return samples.stream().filter(s -> s.seed() == seed).mapToDouble(GenerationAtlas.Sample::weight).sum();
    }
}
