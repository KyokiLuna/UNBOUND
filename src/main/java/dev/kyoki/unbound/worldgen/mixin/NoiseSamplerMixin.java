package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.LogicalSampler;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NoiseConfig.class)
public abstract class NoiseSamplerMixin {
    @Inject(method = "getOrCreateSampler", at = @At("RETURN"))
    private void unbound$identify(RegistryKey<DoublePerlinNoiseSampler.NoiseParameters> key, CallbackInfoReturnable<DoublePerlinNoiseSampler> cir) {
        ((LogicalSampler)cir.getReturnValue()).unbound$key(key);
    }
}
