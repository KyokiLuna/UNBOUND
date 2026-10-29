package dev.kyoki.unbound.worldgen;

import net.minecraft.registry.RegistryKey;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;

/** Metadata attached to vanilla's surface/material samplers by a thin mixin. */
public interface LogicalSampler {
    RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> unbound$key();
    void unbound$key(RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> key);
}
