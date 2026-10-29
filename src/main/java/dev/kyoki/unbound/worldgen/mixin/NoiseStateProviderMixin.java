package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.FeatureNoise;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.gen.stateprovider.AbstractNoiseBlockStateProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AbstractNoiseBlockStateProvider.java:28-36: retain configured seed and parameters while charting the unscaled BlockPos. */
@Mixin(AbstractNoiseBlockStateProvider.class)
public abstract class NoiseStateProviderMixin {
    @Shadow @Final protected long seed;
    @Shadow @Final protected DoublePerlinNoiseSampler.NoiseParameters noiseParameters;

    @Inject(method = "getNoiseValue", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalProviderNoise(BlockPos pos, double scale, CallbackInfoReturnable<Double> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(FeatureNoise.sample(context, seed, noiseParameters, pos, scale, false));
    }
}
