package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalSampler;
import dev.kyoki.unbound.worldgen.SurfaceNoise;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DoublePerlinNoiseSampler.class)
public abstract class DoublePerlinSamplerMixin implements LogicalSampler {
    @Unique private RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> unbound$key;
    @Unique private boolean unbound$nativeChart;
    @Override public RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> unbound$key() { return unbound$key; }
    @Override public void unbound$key(RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> key) { this.unbound$key = key; }
    @Override public boolean unbound$isNativeChart() { return unbound$nativeChart; }
    @Override public void unbound$markNativeChart() { unbound$nativeChart = true; }

    @Inject(method = "sample", at = @At("HEAD"), cancellable = true)
    private void unbound$sample(double x, double y, double z, CallbackInfoReturnable<Double> cir) {
        if (unbound$nativeChart) return;
        GenerationContext context = GenerationContext.current();
        if (context != null && unbound$key != null) cir.setReturnValue(SurfaceNoise.sample(context, unbound$key, x, y, z));
    }
}
