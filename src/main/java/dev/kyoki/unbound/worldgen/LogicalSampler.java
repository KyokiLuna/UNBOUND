package dev.kyoki.unbound.worldgen;

import net.minecraft.registry.RegistryKey;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;

/** Metadata attached to vanilla samplers by a thin mixin; native chart ownership is one-way. */
public interface LogicalSampler {
    RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> unbound$key();
    void unbound$key(RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> key);
    boolean unbound$isNativeChart();
    void unbound$markNativeChart();
}
