package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import org.junit.jupiter.api.Test;

class GenerationPositionSeedTest {
    @Test void capturedKernelsFollowCanonicalYScopesAndColumnSeedsAtSignedSlabs() {
        var sampling = new WorldgenSampling(71);
        var atlas = new GenerationAtlas(71, WorldgenSampling.SPACE, LogicalChunkGenerator.ATLAS_SEED_VERSION);
        var origin = new SimulationOrigin(WorldgenSampling.SPACE, ExactInteger.of(17), ExactInteger.of(-31));
        for (int slab : new int[]{-1, 0, 1}) {
            var ySector = ExactInteger.of(slab);
            var context = sampling.logical.context(new FrameState(origin, ySector));
            long physical = atlas.seed(origin, ySector, 8, 9, 11, -37, 13);
            long canonical = atlas.seed(origin, ExactInteger.ZERO, 8, 9, 11, -37, 13);
            long column = atlas.seed(origin, ExactInteger.ZERO, 8, 9, 11, 0, 13);
            assertEquals(physical, context.seed(8, 9, 11, -37, 13));
            context.withCanonicalY(() -> {
                assertEquals(canonical, context.seed(8, 9, 11, -37, 13));
                assertEquals(column, context.columnSeed(8, 9, 11, 13));
                context.withPhysicalY(() -> {
                    assertEquals(physical, context.seed(8, 9, 11, -37, 13));
                    assertEquals(column, context.columnSeed(8, 9, 11, 13));
                    return null;
                });
                assertEquals(canonical, context.seed(8, 9, 11, -37, 13));
                return null;
            });
            assertFalse(context.canonicalY());
            assertEquals(physical, context.seed(8, 9, 11, -37, 13));
            assertEquals(column, context.columnSeed(8, 9, 11, 13));
        }
    }
}
