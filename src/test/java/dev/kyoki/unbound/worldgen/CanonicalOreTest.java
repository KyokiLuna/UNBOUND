package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigInteger;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.random.RandomSplitter;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

class CanonicalOreTest {
    @Test void veinThresholdsAndPositionSeedsReceiveCanonicalYInBothOverlaps() {
        var sampling = new WorldgenSampling(71);
        FrameState origin = FrameState.zero(WorldgenSampling.SPACE);
        var first = sampling.logical.context(origin);
        for (int sector : new int[]{-1, 1}) {
            int logicalY = sector < 0 ? -30 : 20;
            var shifted = sampling.logical.context(new FrameState(origin.origin(), BigInteger.valueOf(sector)));
            var pos = new DensityFunction.UnblendedNoisePos(11, logicalY - sector * FrameConstants.Y_SECTOR_BLOCKS, -37);
            int sourceY = CanonicalOre.sourceY(shifted, pos);
            assertEquals(logicalY, sourceY);
            RandomSplitter splitter = new RandomSplitter() {
                @Override public Random split(int x, int y, int z) {
                    assertTrue(shifted.canonicalY()); assertSame(shifted, GenerationContext.current());
                    assertEquals(logicalY, y);
                    return Random.create(shifted.seed(8, 9, x, y, z));
                }
                @Override public Random split(String seed) { throw new UnsupportedOperationException(); }
                @Override public void addDebugInfo(StringBuilder info) { }
            };
            assertEquals(Random.create(first.seed(8, 9, 11, logicalY, -37)).nextLong(),
                    CanonicalOre.split(shifted, splitter, pos.blockX(), sourceY, pos.blockZ()).nextLong());
            assertFalse(shifted.canonicalY()); assertNull(GenerationContext.current());
        }
    }
}
