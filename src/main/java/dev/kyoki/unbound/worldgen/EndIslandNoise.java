package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.EndGenerationAddress;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.noise.SimplexNoiseSampler;
import net.minecraft.util.math.random.CheckedRandom;

/** Native End island sampling on bounded charts, retaining its one finite central island at logical zero. */
public final class EndIslandNoise {
    private static final int NATIVE_INNER = 1024, NATIVE_OUTER = 2048;
    private final SimplexNoiseSampler sampler;

    public EndIslandNoise(long seed) {
        CheckedRandom random = new CheckedRandom(seed);
        random.skip(17292); // DensityFunctionTypes.EndIslands.java:457-460.
        sampler = new SimplexNoiseSampler(random);
    }

    public double sample(GenerationContext context, int physicalX, int physicalZ) {
        var local = EndGenerationAddress.nearOrigin(context.frame().origin(), physicalX, physicalZ, NATIVE_OUTER);
        if (local.isPresent()) {
            var position = local.get();
            int radius = Math.max(Math.abs(position.x()), Math.abs(position.z()));
            double nativeValue = density(position.x(), position.z(), true);
            if (radius <= NATIVE_INNER) return nativeValue;
            double t = (radius - NATIVE_INNER) / (double)(NATIVE_OUTER - NATIVE_INNER);
            double weight = t * t * t * (10 + t * (-15 + 6 * t));
            return nativeValue + weight * (outer(context, physicalX, physicalZ) - nativeValue);
        }
        return outer(context, physicalX, physicalZ);
    }

    private double outer(GenerationContext context, int x, int z) {
        double value = 0;
        for (GenerationAtlas.Sample sample : context.address().samples(x, z))
            value += sample.weight() * density(sample.noiseX(), sample.noiseZ(), false);
        return value;
    }

    private double density(int blockX, int blockZ, boolean centralIsland) {
        // Preserve native truncating divisions and float arithmetic. Products use bounded doubles so
        // EndIslands.java:468's overflowing int x*x cannot manufacture distant central islands.
        int x = blockX / 8, z = blockZ / 8, i = x / 2, j = z / 2, k = x % 2, l = z % 2;
        float value = centralIsland ? MathHelper.clamp(100.0f - (float)Math.sqrt((double)x * x + (double)z * z) * 8.0f, -100.0f, 80.0f) : -100.0f;
        for (int dx = -12; dx <= 12; dx++) for (int dz = -12; dz <= 12; dz++) {
            long px = (long)i + dx, pz = (long)j + dz;
            if (px * px + pz * pz <= 4096L || !(sampler.sample(px, pz) < -0.9f)) continue;
            float scale = (MathHelper.abs(px) * 3439.0f + MathHelper.abs(pz) * 147.0f) % 13.0f + 9.0f;
            float ox = k - dx * 2, oz = l - dz * 2;
            float island = MathHelper.clamp(100.0f - MathHelper.sqrt(ox * ox + oz * oz) * scale, -100.0f, 80.0f);
            value = Math.max(value, island);
        }
        return (value - 8.0) / 128.0;
    }
}
