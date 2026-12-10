package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeBaseNoiseHost;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;
import net.minecraft.util.math.noise.OctavePerlinNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(InterpolatedNoiseSampler.class)
public interface NativeBaseNoiseInterpolatedAccess extends NativeBaseNoiseHost.InterpolatedAccess {
    @Override @Accessor("interpolationNoise") OctavePerlinNoiseSampler unbound$baseSelector();
    @Override @Accessor("lowerInterpolatedNoise") OctavePerlinNoiseSampler unbound$baseLower();
    @Override @Accessor("upperInterpolatedNoise") OctavePerlinNoiseSampler unbound$baseUpper();
    @Override @Accessor("scaledXzScale") double unbound$baseScaledXz();
    @Override @Accessor("scaledYScale") double unbound$baseScaledY();
    @Override @Accessor("xzFactor") double unbound$baseXzFactor();
    @Override @Accessor("yFactor") double unbound$baseYFactor();
    @Override @Accessor("smearScaleMultiplier") double unbound$baseSmear();
}
