package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.math.BigInteger;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import org.junit.jupiter.api.Test;

class FeatureNoiseTest {
    @Test void configuredFeatureNoiseIsIdenticalAcrossHorizontalAndVerticalFrames() {
        var sampling = new WorldgenSampling(19);
        BigInteger huge = BigInteger.TEN.pow(100);
        var origin = new SimulationOrigin(WorldgenSampling.SPACE, huge, huge.negate());
        var first = sampling.logical.context(new FrameState(origin, BigInteger.ZERO));
        var second = sampling.logical.context(new FrameState(origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS), BigInteger.ONE));
        var a = new BlockPos(73, 91, -45);
        var b = a.add(-FrameConstants.SECTOR_BLOCKS, -FrameConstants.Y_SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS);
        var parameters = new DoublePerlinNoiseSampler.NoiseParameters(-4, 1.0);
        for (boolean floats : new boolean[]{false, true}) for (double scale : new double[]{1, .003125f, .33333334f}) {
            assertEquals(FeatureNoise.sample(first, 12345, parameters, a, scale, floats),
                    FeatureNoise.sample(second, 12345, parameters, b, scale, floats));
        }
    }

    @Test void configuredSeedAndNoiseParametersBothAffectTheField() {
        var sampling = new WorldgenSampling(55);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var pos = new BlockPos(10001, 64, 17777);
        var parameters = new DoublePerlinNoiseSampler.NoiseParameters(-4, 1.0);
        double first = FeatureNoise.sample(context, 7, parameters, pos, .25, false);
        assertTrue(Double.isFinite(first));
        assertEquals(first, FeatureNoise.sample(context, 7, parameters, pos, .25, false));
        assertNotEquals(first, FeatureNoise.sample(context, 8, parameters, pos, .25, false));
        assertNotEquals(first, FeatureNoise.sample(context, 7, new DoublePerlinNoiseSampler.NoiseParameters(-3, 1.0), pos, .25, false));
    }
}
