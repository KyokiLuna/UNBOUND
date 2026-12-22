package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import java.math.BigInteger;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.HeightContext;
import net.minecraft.world.gen.YOffset;
import org.junit.jupiter.api.Test;

/** The real generator must sample a logical column before clipping its translated physical window. */
class VerticalGenerationTest {
    @Test void repeatedHeightAnchorsReuseTheCapturedProjectionAndRespectCanonicalScopes() {
        var sampling = new WorldgenSampling(0x71ca1L);
        var frame = FrameState.zero(WorldgenSampling.SPACE).movedPages(1);
        var context = sampling.logical.context(frame);
        context.run(() -> {
            int sea = sampling.logical.getSeaLevel(), minimum = sampling.logical.getMinimumY();
            assertEquals(63 - 256, sea);
            assertEquals(-64 - 256, minimum);
            assertEquals(128, context.physicalGenerationHeight(63, 128, 256));
            assertEquals(256, context.physicalGenerationHeight(63, 256, 512));
            assertEquals(-400, context.physicalGenerationHeight(-64, -512, -400));
            assertEquals(-448, context.physicalGenerationHeight(-64, -512, -448));
            assertEquals(sea, sampling.logical.getSeaLevel());
            assertEquals(minimum, sampling.logical.getMinimumY());
            context.withCanonicalY(() -> {
                assertEquals(63, sampling.logical.getSeaLevel());
                assertEquals(-64, sampling.logical.getMinimumY());
                return null;
            });
            var bean = java.lang.management.ManagementFactory.getThreadMXBean();
            if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemoryEnabled()) return;
            long thread = Thread.currentThread().getId();
            int sum = 0;
            for (int i = 0; i < 4096; i++) sum += sampling.logical.getSeaLevel() + sampling.logical.getMinimumY();
            long start = allocation.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 4096; i++) sum += sampling.logical.getSeaLevel() + sampling.logical.getMinimumY();
            long bytes = allocation.getThreadAllocatedBytes(thread) - start;
            assertEquals((sea + minimum) * 8192, sum);
            assertTrue(bytes < 8192L * 32, "bytes per generation height query " + bytes / 8192);
        });
    }

    @Test void adjacentVerticalFrameProjectsTheSameSurface() {
        var sampling = new WorldgenSampling(0x71ca1L);
        var view = HeightLimitView.create(-2032, 4064);
        var zero = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        int expected = zero.call(() -> sampling.logical.getHeight(216, 280, Heightmap.Type.WORLD_SURFACE_WG, view, sampling.logical.noise(zero)));
        assertTrue(expected >= -64 && expected < 320, "reference terrain has a real surface");
        var raised = sampling.logical.context(new FrameState(zero.frame().origin(), BigInteger.ONE));
        int actual = raised.call(() -> sampling.logical.getHeight(216, 280, Heightmap.Type.WORLD_SURFACE_WG, view, sampling.logical.noise(raised)));
        assertEquals(expected - 2048, actual, "the same logical surface must occur 2048 physical blocks lower");
    }

    @Test void actualVanillaHeightAnchorsRetainTheWholeLogicalBand() {
        var sampling = new WorldgenSampling(0x71ca1L);
        var zero = FrameState.zero(WorldgenSampling.SPACE);
        for (int sector : new int[]{-1, 0, 1}) {
            var context = sampling.logical.context(new FrameState(zero.origin(), BigInteger.valueOf(sector)));
            context.run(() -> {
                var heights = new HeightContext(sampling.logical, HeightLimitView.create(-2032, 4064));
                assertEquals(-64 - sector * 2048, YOffset.aboveBottom(0).getY(heights));
                assertEquals(319 - sector * 2048, YOffset.belowTop(0).getY(heights));
                assertEquals(63 - sector * 2048, YOffset.fixed(63).getY(heights));
                assertEquals(63 - sector * 2048, sampling.logical.getSeaLevel());
                assertEquals(-64 - sector * 2048, sampling.logical.getMinimumY());
                assertEquals(384, sampling.logical.getWorldHeight());
            });
        }
    }

    @Test void farVoidGenerationGettersStayBoundedWithoutNarrowingTheLogicalOrigin() {
        var sampling = new WorldgenSampling(0x71ca1L);
        var zero = FrameState.zero(WorldgenSampling.SPACE);
        for (int sign : new int[]{-1, 1}) {
            var context = sampling.logical.context(new FrameState(zero.origin(), BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(sign))));
            context.run(() -> {
                assertEquals(sign > 0 ? -2032 : 2032, sampling.logical.getSeaLevel());
                assertEquals(sign > 0 ? -2032 : 2032, sampling.logical.getMinimumY());
                assertEquals(384, sampling.logical.getWorldHeight());
            });
        }
    }

    @Test void realNoiseColumnsAgreeAcrossBothClippedVerticalOverlaps() {
        var sampling = new WorldgenSampling(0x71ca1L);
        var view = HeightLimitView.create(-2032, 4064);
        var zero = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        for (int x : new int[]{216, 300, 484}) for (int z : new int[]{280, 408}) {
            var reference = zero.call(() -> sampling.logical.getColumnSample(x, z, view, sampling.logical.noise(zero)));
            for (int sector : new int[]{-1, 1}) {
                var shifted = sampling.logical.context(new FrameState(zero.frame().origin(), BigInteger.valueOf(sector)));
                var actual = shifted.call(() -> sampling.logical.getColumnSample(x, z, view, sampling.logical.noise(shifted)));
                int min = sector > 0 ? 16 : -64;
                int max = sector > 0 ? 320 : -16;
                for (int y = min; y < max; y++) assertEquals(reference.getState(y), actual.getState(y - sector * 2048),
                        "native noise+aquifer+ore column x=" + x + " y=" + y + " z=" + z + " sector=" + sector);
            }
        }
    }
}

