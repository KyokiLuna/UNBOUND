package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;

/** Surface writes stay physical; only the sampled coordinate and seed are charted. */
public final class SurfaceNoise {
    private SurfaceNoise() { }

    public static double sample(GenerationContext context, RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> key, double x, double y, double z) {
        double scale = switch (key.getValue().getPath()) {
            case "badlands_pillar" -> 0.2;
            case "badlands_pillar_roof" -> 0.75;
            case "iceberg_pillar" -> 1.28;
            case "iceberg_pillar_roof" -> 1.17;
            default -> 1.0;
        };
        int physicalX = Math.toIntExact(Math.round(x / scale));
        int physicalZ = Math.toIntExact(Math.round(z / scale));
        double result = 0;
        for (GenerationAtlas.Sample sample : context.address().samples(physicalX, physicalZ)) {
            result += sample.weight() * GenerationContext.raw(() -> context.generator().tile(context.worldSeed()).config().getOrCreateSampler(key)
                    .sample(sample.noiseX() * scale, y, sample.noiseZ() * scale));
        }
        return result;
    }
}
