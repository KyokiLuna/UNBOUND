package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenerationAtlasTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final BigInteger TILE = BigInteger.valueOf(1 << 20);
    private static final BigInteger SECTOR = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS);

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
