package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenerationSeedPolicyTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final long WORLD_SEED = 731;
    private static final int VERSION = 2;

    @Test void capturedWideFieldsKeepThePreProjectionPositionStream() {
        // Frozen against c22fc23 so a shared change to both encoders cannot bless itself.
        var stream = new GenerationSeed.Positions(-181, SPACE, VERSION, CoordinateIdentity.COMPACT_NUMERIC);
        var n = ExactInteger.parse("10^(10^100)");
        List<ExactInteger> bases = List.of(ExactInteger.parse("10^5000"), ExactInteger.of(BigInteger.TEN.pow(5000)),
                n, n.add(ExactInteger.of(11)).divide(ExactInteger.of(7)), ExactInteger.parse("TREE(3)"));
        long[] expected = {9103999606023693723L, 9103999606023693723L, 4577048240659997732L,
                8994020473862194169L, 6729824605637640092L};
        for (int i = 0; i < bases.size(); i++) {
            var base = bases.get(i);
            assertEquals(expected[i], stream.hashAt(-11, 19, stream.new Axis(base), Integer.MIN_VALUE,
                    stream.new Axis(base.negate()), Integer.MIN_VALUE,
                    stream.new Axis(base.add(ExactInteger.of(33))), Integer.MAX_VALUE));
        }
    }

    @Test void capturedFieldsKeepExactMarkersThroughSignedCarries() {
        var power = ExactInteger.pow2(ExactInteger.of(4096));
        var decimal = ExactInteger.parse("10^5000");
        var radix = ExactInteger.of(BigInteger.TEN.pow(5000));
        var mersenne = ExactInteger.parse("2^256-1").multiply(ExactInteger.parse("2^192-1"));
        for (var identity : CoordinateIdentity.values()) {
            var stream = new GenerationSeed.Positions(WORLD_SEED, SPACE, VERSION, identity);
            for (var base : List.of(power, power.subtract(ExactInteger.ONE), power.multiply(ExactInteger.TWO).add(ExactInteger.of(17)),
                    decimal, radix, mersenne.shiftLeft(5000), mersenne.shiftLeft(5000).subtract(ExactInteger.ONE),
                    ExactInteger.parse("10^(10^100)"),
                    ExactInteger.parse("TREE(3)"))) {
                var x = stream.new Axis(base);
                var y = stream.new Axis(base.negate());
                var z = stream.new Axis(ExactInteger.ZERO);
                for (int offset : new int[]{Integer.MIN_VALUE, -18, -17, -1, 0, 1, 17, 18, Integer.MAX_VALUE}) {
                    assertEquals(stream.hash(-11, 19, base.add(ExactInteger.of(offset)),
                                    base.negate().add(ExactInteger.of(offset)), ExactInteger.of(~offset)),
                            stream.hashAt(-11, 19, x, offset, y, offset, z, ~offset));
                }
            }
        }
    }

    @Test void coldPositionSeedsDoNotRepeatMagnitudeWorkAcrossTheWholeVerticalWindow() {
        var n = ExactInteger.parse("10^(10^100)");
        var origin = new SimulationOrigin(SPACE, n.shiftRight(17), n.negate().shiftRight(17));
        var vertical = new VerticalOrigin(n.shiftRight(11), -1);
        var atlas = new GenerationAtlas(WORLD_SEED, SPACE, VERSION, CoordinateIdentity.COMPACT_NUMERIC);
        var seeds = atlas.positionSeeds(origin, vertical);
        var expected = new long[1024];
        var observed = new long[expected.length];
        for (int i = 0; i < expected.length; i++)
            expected[i] = atlas.seed(origin, vertical, 23, 71, 4 * i, 4 * i - 2048, -4 * i);
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        for (int pass = 0; pass < 3; pass++) {
            long initial = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < expected.length; i++)
                observed[i] = seeds.seed(23, 71, 4 * i, 4 * i - 2048, -4 * i);
            long elapsed = System.nanoTime() - start;
            long bytes = bean.getCurrentThreadAllocatedBytes() - initial;
            System.out.println("UNBOUND_POSITION_FIELDS seeds=1024 bytes=" + bytes + " nanos=" + elapsed);
            assertArrayEquals(expected, observed);
            if (pass == 2) assertTrue(bytes < 3L * 1024 * 1024, "allocated " + bytes);
        }
    }

    @Test void bothPoliciesKeepTheHistoricalDensePositionSeed() {
        var omitted = new GenerationSeed.Positions(WORLD_SEED, SPACE, VERSION);
        var legacy = new GenerationSeed.Positions(WORLD_SEED, SPACE, VERSION, CoordinateIdentity.LEGACY);
        var compact = new GenerationSeed.Positions(WORLD_SEED, SPACE, VERSION, CoordinateIdentity.COMPACT_NUMERIC);
        var x = ExactInteger.of(123);
        var y = ExactInteger.of(-37);
        var z = ExactInteger.of(-5);
        long historical = -1463207997153481164L;
        assertEquals(historical, omitted.hash(Long.MIN_VALUE, Long.MAX_VALUE, x, y, z));
        assertEquals(historical, legacy.hash(Long.MIN_VALUE, Long.MAX_VALUE, x, y, z));
        assertEquals(historical, compact.hash(Long.MIN_VALUE, Long.MAX_VALUE, x, y, z));
    }

    @Test void compactPolicyKeepsCoordinateSeedsAcrossEncodingsAndFrames() {
        var compact = ExactInteger.parse("10^5000");
        var radix = ExactInteger.of(BigInteger.TEN.pow(5000));
        var identity = CoordinateIdentity.COMPACT_NUMERIC;
        var stream = new GenerationSeed.Positions(WORLD_SEED, SPACE, VERSION, identity);
        var y = ExactInteger.of(-37);
        var z = ExactInteger.of(9);
        assertEquals(stream.hash(17, -91, radix, y, z), stream.hash(17, -91, compact, y, z));
        assertEquals(GenerationSeed.hash("unbound-position-v1", WORLD_SEED, SPACE, VERSION, identity,
                ExactInteger.of(17), ExactInteger.of(-91), radix, y, z), stream.hash(17, -91, compact, y, z));

        var atlas = new GenerationAtlas(WORLD_SEED, SPACE, VERSION, identity);
        assertEquals(atlas.tileSeed(radix, z), atlas.tileSeed(compact, z));
        var original = new SimulationOrigin(SPACE, compact, z);
        var shifted = new SimulationOrigin(SPACE, radix.add(ExactInteger.ONE), z);
        var captured = atlas.positionSeeds(original, ExactInteger.ZERO);
        assertEquals(captured.seed(17, -91, 123, -37, -5),
                atlas.seed(shifted, ExactInteger.ZERO, 17, -91, 123 - FrameConstants.SECTOR_BLOCKS, -37, -5));

        var rings = new LogicalStrongholdRings(WORLD_SEED, SPACE, List.of(), identity);
        assertEquals(rings.biomeSeed(new LogicalChunkKey(SPACE, radix, z)), rings.biomeSeed(new LogicalChunkKey(SPACE, compact, z)));
        var terrain = new VerticalTerrain(WORLD_SEED, SPACE, VERSION, identity);
        assertEquals(terrain.at(radix, y, z).sample(0, 0, 0), terrain.at(compact, y, z).sample(0, 0, 0));
    }
}
