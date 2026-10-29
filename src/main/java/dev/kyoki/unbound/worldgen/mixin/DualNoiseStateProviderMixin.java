package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.FeatureNoise;
import dev.kyoki.unbound.worldgen.GenerationContext;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.gen.stateprovider.DualNoiseBlockStateProvider;
import net.minecraft.world.gen.stateprovider.NoiseBlockStateProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** DualNoiseBlockStateProvider.java:56-57: map the BlockPos before the vanilla float multiply. */
@Mixin(DualNoiseBlockStateProvider.class)
public abstract class DualNoiseStateProviderMixin extends NoiseBlockStateProvider {
    @Shadow @Final private DoublePerlinNoiseSampler.NoiseParameters slowNoiseParameters;
    @Shadow @Final private float slowScale;

    protected DualNoiseStateProviderMixin(long seed, DoublePerlinNoiseSampler.NoiseParameters parameters, float scale, List<BlockState> states) {
        super(seed, parameters, scale, states);
    }

    @Inject(method = "getSlowNoiseValue", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalSlowNoise(BlockPos pos, CallbackInfoReturnable<Double> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(FeatureNoise.sample(context, seed, slowNoiseParameters, pos, slowScale, true));
    }
}
