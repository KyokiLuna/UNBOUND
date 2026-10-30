package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

/** A geometry content revision must not silently replace Phase 4's accepted sampling/random identities. */
class GenerationVersionTest {
    @Test void contentRevisionRetainsAcceptedAtlasAndPositionSeeds() {
        long seed = 0x5eed_2026L;
        var sampling = new WorldgenSampling(seed);
        var accepted = new GenerationAtlas(seed, WorldgenSampling.SPACE, 2);
        assertTrue(LogicalChunkGenerator.WORLDGEN_VERSION > 2, "changed generated entity output needs a new pager content stamp");
        for (BigInteger tile : new BigInteger[]{BigInteger.ZERO, BigInteger.TEN.pow(12), BigInteger.TEN.pow(100).negate()}) {
            var frame = WorldgenSampling.tileFrame(tile, tile.negate());
            var context = sampling.logical.context(frame);
            var legacy = accepted.map(frame.origin(), frame.ySector(), 0, 0);
            for (int[] xz : new int[][]{{0, 0}, {-1, 1}, {12344, 54320}, {-2048, 2048}}) {
                assertEquals(legacy.samples(xz[0], xz[1]), context.address().samples(xz[0], xz[1]),
                        "density/climate chart identities must retain atlas version 2");
                assertEquals(accepted.seed(frame.origin(), frame.ySector(), 17, 23, xz[0], 64, xz[1]),
                        context.seed(17, 23, xz[0], 64, xz[1]),
                        "structure, feature and entity random streams must retain atlas version 2");
            }
        }
    }
}
