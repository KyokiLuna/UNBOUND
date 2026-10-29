package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigInteger;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

class CanonicalAquiferTest {
    @Test void aquiferReceivesTheSameCanonicalYAndSeedFromOverlappingSlabs() {
        var sampling = new WorldgenSampling(99);
        var origin = FrameState.zero(WorldgenSampling.SPACE);
        var first = sampling.logical.context(origin);
        var shifted = sampling.logical.context(new FrameState(origin.origin(), BigInteger.ONE));
        int[] seenY = {0}; long[] seenSeed = {0};
        AquiferSampler delegate = new AquiferSampler() {
            @Override public BlockState apply(DensityFunction.NoisePos pos, double density) {
                assertTrue(shifted.canonicalY());
                assertSame(shifted, GenerationContext.current());
                seenY[0] = pos.blockY(); seenSeed[0] = shifted.seed(7, 8, pos.blockX(), pos.blockY(), pos.blockZ());
                return Blocks.WATER.getDefaultState();
            }
            @Override public boolean needsFluidTick() { return true; }
        };
        var wrapped = CanonicalAquifer.wrap(shifted, delegate);
        assertTrue(wrapped.apply(new DensityFunction.UnblendedNoisePos(31, 91 - FrameConstants.Y_SECTOR_BLOCKS, -17), -1).isOf(Blocks.WATER));
        assertEquals(91, seenY[0]);
        assertEquals(first.seed(7, 8, 31, 91, -17), seenSeed[0]);
        assertTrue(wrapped.needsFluidTick());
        assertFalse(shifted.canonicalY()); assertNull(GenerationContext.current());
    }

    @Test void canonicalFluidThresholdsAndSurfaceSentinelMatchTheVanillaSource() {
        var sampling = new WorldgenSampling(23);
        var shifted = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(), BigInteger.ONE));
        var fluids = CanonicalAquifer.fluids(sampling.logical.settings().value());
        assertTrue(fluids.getFluidLevel(0, -55, 0).getBlockState(-55).isOf(Blocks.LAVA));
        assertTrue(fluids.getFluidLevel(0, -54, 0).getBlockState(-54).isOf(Blocks.WATER));
        assertTrue(fluids.getFluidLevel(0, 63, 0).getBlockState(63).isAir());
        assertEquals(72, CanonicalAquifer.sourceSurfaceHeight(shifted, 72 - FrameConstants.Y_SECTOR_BLOCKS));
        assertEquals(Integer.MAX_VALUE, CanonicalAquifer.sourceSurfaceHeight(shifted, Integer.MAX_VALUE));
    }
}
