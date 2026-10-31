package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import org.junit.jupiter.api.Test;

class GenerationPositionSeedTest {
    @Test void nestedRawAndExceptionalScopesRestoreOnlyTheirCapturedOwner() throws Exception {
        var sampling = new WorldgenSampling(71);
        var outer = sampling.logical.context(new FrameState(SimulationOrigin.zero(WorldgenSampling.SPACE), ExactInteger.ZERO));
        var inner = sampling.logical.context(outer.frame().movedPages(1));
        assertNull(GenerationContext.current());
        outer.call(() -> {
            assertSame(outer, GenerationContext.current());
            assertThrows(IllegalStateException.class, () -> GenerationContext.raw(() -> {
                assertNull(GenerationContext.current());
                inner.run(() -> assertSame(inner, GenerationContext.current()));
                assertNull(GenerationContext.current());
                throw new IllegalStateException("raw scope failure");
            }));
            assertSame(outer, GenerationContext.current());
            return null;
        });
        assertNull(GenerationContext.current(), "idle worker retains no generation owner");
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                assertNull(GenerationContext.current());
                assertThrows(IllegalStateException.class, () -> inner.call(() -> {
                    assertSame(inner, GenerationContext.current());
                    throw new IllegalStateException("worker scope failure");
                }));
                assertNull(GenerationContext.current());
            }).get();
            worker.submit(() -> assertNull(GenerationContext.current(), "reused worker has no previous owner")).get();
        } finally { worker.shutdownNow(); }
    }

    @Test void pageOffsetUsesTheSameLogicalPositionSeedsAndCanonicalFeatureStreams() {
        var sampling = new WorldgenSampling(71);
        var huge = ExactInteger.parse("2^(10^100)");
        var horizontal = new SimulationOrigin(WorldgenSampling.SPACE, huge, huge.negate());
        var zero = sampling.logical.context(new FrameState(horizontal, ExactInteger.ZERO));
        for (int page : new int[]{-9, -1, 1, 7, 9}) {
            var frame = new FrameState(horizontal, ExactInteger.ZERO).movedPages(page);
            var shifted = sampling.logical.context(frame);
            int y = -37 - page * 256;
            assertEquals(zero.seed(8, 9, 11, -37, 13), shifted.seed(8, 9, 11, y, 13));
            shifted.withCanonicalY(() -> {
                assertEquals(zero.seed(8, 9, 11, -37, 13), shifted.seed(8, 9, 11, -37, 13));
                assertEquals(zero.columnSeed(8, 9, 11, 13), shifted.columnSeed(8, 9, 11, 13));
                return null;
            });
        }
    }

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
