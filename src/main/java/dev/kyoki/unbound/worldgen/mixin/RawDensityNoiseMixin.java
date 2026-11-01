package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.RawOffsetSamples;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Raw chart leaves bypass ChunkNoiseSampler's child caches; retain their exact native noise reuse. */
@Mixin(DensityFunction.Noise.class)
public abstract class RawDensityNoiseMixin {
    @Redirect(method = "sample(DDD)D", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/math/noise/DoublePerlinNoiseSampler;sample(DDD)D"))
    private double unbound$rawNoise(DoublePerlinNoiseSampler sampler, double x, double y, double z) {
        return RawOffsetSamples.sample((DensityFunction.Noise)(Object)this, x, y, z);
    }
}
