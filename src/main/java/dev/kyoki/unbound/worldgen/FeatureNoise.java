package dev.kyoki.unbound.worldgen;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.util.math.random.CheckedRandom;
import net.minecraft.util.math.random.ChunkRandom;

/** Configured feature/provider noise, sampled from its known block address before any scaling or float conversion. */
public final class FeatureNoise {
    private record Key(long tileSeed, long configuredSeed, DoublePerlinNoiseSampler.NoiseParameters parameters) { }
    private static final Map<Key, DoublePerlinNoiseSampler> CACHE = new LinkedHashMap<>(128, .75f, true);

    private FeatureNoise() { }

    private static synchronized DoublePerlinNoiseSampler sampler(long tileSeed, long configuredSeed,
                                                                 DoublePerlinNoiseSampler.NoiseParameters parameters) {
        Key key = new Key(tileSeed, configuredSeed, parameters);
        var found = CACHE.get(key);
        if (found == null) {
            long seed = mix(tileSeed ^ mix(configuredSeed ^ 0x46454154555245L));
            found = GenerationContext.raw(() -> DoublePerlinNoiseSampler.create(new ChunkRandom(new CheckedRandom(seed)), parameters));
            CACHE.put(key, found);
            if (CACHE.size() > 128) CACHE.remove(CACHE.keySet().iterator().next());
        }
        return found;
    }

    public static double sample(GenerationContext context, long configuredSeed,
                                DoublePerlinNoiseSampler.NoiseParameters parameters, BlockPos pos, double scale, boolean floatCoordinates) {
        int y = context.generator().logicalY(context.frame(), pos.getY());
        double result = 0;
        for (var domain : context.address().samples(pos.getX(), pos.getZ())) {
            var noise = sampler(domain.seed(), configuredSeed, parameters);
            // DualNoiseBlockStateProvider multiplies floats. Keep that behavior after the chart has bounded the coordinates.
            double xSample = floatCoordinates ? (float) domain.sampleX() * (float) scale : domain.sampleX() * scale;
            double ySample = floatCoordinates ? (float) y * (float) scale : y * scale;
            double zSample = floatCoordinates ? (float) domain.sampleZ() * (float) scale : domain.sampleZ() * scale;
            result += domain.weight() * GenerationContext.raw(() -> noise.sample(xSample, ySample, zSample));
        }
        return result;
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
