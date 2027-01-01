package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.lang.management.ManagementFactory;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.HeightLimitView;
import org.junit.jupiter.api.Test;

class GenerationFrameProjectionTest {
    private static GenerationContext captured(LogicalChunkGenerator generator, ExactInteger sector, int page) {
        var space = new SpaceId(generator.logicalDimension().toString());
        var origin = new SimulationOrigin(space, sector, sector.negate());
        return generator.context(new FrameState(origin, sector, page));
    }

    @Test void oldWorkerStillUsesItsOwnSourceBandAndOwnerAfterFrameReplacement() {
        for (String dimension : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            for (var name : new String[]{"0", "1", "2^63", "2^4096", "10^4120", "10^(10^100)", "TREE(3)"}) {
                var n = ExactInteger.parse(name);
                var first = captured(generator, n, -1);
                var second = captured(generator, n.negate(), 7);
                var work = CompletableFuture.runAsync(() -> verify(first));
                verify(second);
                work.join();
            }
        }
    }

    private static void verify(GenerationContext context) {
        var frame = context.frame();
        for (int bottom : new int[]{-4064, -2032, -384, -256, -64, -1, 0, 64, 128, 256, 1920, 2032}) {
            for (int height : new int[]{1, 16, 128, 384, 4064}) {
                int top = bottom + height;
                var expected = VerticalTerrain.window(context.generator().verticalProfile(), frame.verticalOrigin(), bottom, top);
                assertEquals(expected, context.terrainWindow(bottom, top));
            }
            var y = frame.originYBlocks().add(ExactInteger.of(bottom));
            var key = frame.origin().chunkKey(new PhysicalChunkPosition(bottom, -bottom));
            var owner = ExtensionOreGeneration.owner(context, bottom, y, -bottom);
            assertEquals(key.x(), owner.x());
            assertEquals(key.z(), owner.z());
            assertEquals(y, owner.y());
        }
        assertThrows(IllegalArgumentException.class, () -> context.terrainWindow(1, 1));
    }

    @Test void physicalHalosNeverWrapAtEitherIntegerEdge() {
        var profile = VerticalTerrain.Profile.NORMAL;
        var projection = new VerticalTerrain.ProjectedBand(profile, ExactInteger.ZERO, -64, 320);
        int low = Integer.MIN_VALUE, high = Integer.MAX_VALUE;
        for (var range : new int[][]{{low, low + 16, low + 80}, {high - 16, high, high - 80}}) {
            var expected = new VerticalTerrain.Window(profile, range[2], range[2]);
            assertEquals(expected, projection.window(range[0], range[1]));
            assertEquals(expected, VerticalTerrain.window(profile, ExactInteger.ZERO, range[0], range[1]));
        }
    }

    @Test void lightProjectionKeepsTheFullNativeFeatureBandAndCheckedPageOffset() {
        for (var name : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(name);
            var p = ExactInteger.parse("10^(10^100)");
            for (var y : new ExactInteger[]{ExactInteger.ZERO, ExactInteger.ONE, ExactInteger.ONE.negate(), p, p.negate()}) {
                for (int page : new int[]{-2, -1, 0, 1, 2}) {
                    var context = captured(generator, y, page);
                    var origin = context.frame().verticalOrigin();
                    for (int bottom = -1024; bottom <= 1024; bottom += 16) {
                        var view = HeightLimitView.create(bottom, 16);
                        boolean expected = context.originYBlocks().signum() != 0
                                && generator.nativeStratum().physicalBand(origin, bottom, bottom + 16).isPresent();
                        assertEquals(expected, CanonicalLighting.needsProjection(context, view));
                    }
                }
            }
            var moved = captured(generator, ExactInteger.ZERO, 1);
            assertThrows(ArithmeticException.class, () -> CanonicalLighting.needsProjection(moved,
                    HeightLimitView.create(Integer.MAX_VALUE - 32, 16)));
        }
    }

    @Test void repeatedNativeBandChecksDoNotReprojectTheFrame() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var near = captured(generator, ExactInteger.ZERO, 1);
        var far = captured(generator, ExactInteger.parse("10^(10^100)"), -1);
        var views = new HeightLimitView[64];
        for (int i = 0; i < views.length; i++) views[i] = HeightLimitView.create((i - 32) * 16, 16);
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        for (int pass = 0; pass < 3; pass++) {
            int hits = 0;
            long initial = bean.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
            for (int i = 0; i < 4096; i++) {
                if (CanonicalLighting.needsProjection(near, views[i & 63])) hits++;
                if (CanonicalLighting.needsProjection(far, views[i & 63])) hits++;
            }
            long elapsed = System.nanoTime() - start, bytes = bean.getCurrentThreadAllocatedBytes() - initial;
            assertEquals(1024, hits, "all 256 blocks, including the upper half above the Nether noise shape");
            System.out.println("UNBOUND_NATIVE_BAND hits=" + hits + " bytes=" + bytes + " nanos=" + elapsed);
            if (pass == 2) assertTrue(bytes < 8192L * 16, "native band checks allocated " + bytes);
        }
    }

    @Test void repeatedBandsDoNotRebuildCompactFrameArithmetic() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var sector = ExactInteger.parse("10^(10^100)");
        // Real distant frames are quotients, with finite factors in the coefficient.
        var origin = new SimulationOrigin(new SpaceId(generator.logicalDimension().toString()),
                sector.shiftRight(17), sector.negate().shiftRight(17));
        var context = generator.context(new FrameState(origin, sector.shiftRight(11), -1));
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var y = context.frame().originYBlocks();
        var batch = new Object[2048];
        for (int pass = 0; pass < 3; pass++) {
            long initial = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < batch.length; i += 2) {
                int bottom = ((i & 63) - 32) * 64;
                batch[i] = context.terrainWindow(bottom, bottom + 160);
                batch[i + 1] = ExtensionOreGeneration.owner(context, i % 11 - 5, y, 5 - i % 11);
            }
            long elapsed = System.nanoTime() - start;
            long bytes = bean.getCurrentThreadAllocatedBytes() - initial;
            System.out.println("UNBOUND_FRAME_BANDS pairs=1024 bytes=" + bytes + " nanos=" + elapsed);
            for (int i = 0; i < batch.length; i += 2) {
                assertEquals(((i & 63) - 32) * 64 - 64, ((VerticalTerrain.Window)batch[i]).nativeTop());
                assertEquals(y, ((ExtensionOreGeneration.Owner)batch[i + 1]).y());
            }
            if (pass == 2) assertTrue(bytes < 2L * 1024 * 1024, "repeated exact frame projections allocated " + bytes);
        }
    }
}
