package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenerationSeedPolicyTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final long WORLD_SEED = 731;
    private static final int VERSION = 2;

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
