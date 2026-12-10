package dev.kyoki.unbound.perf.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.RawOffsetSamples;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts only grids that supplied an exact value to the real native block fill. */
@Mixin(value = RawOffsetSamples.class, remap = false)
abstract class NativeDensityProbeMixin {
    @Inject(method = "withNativeDensity", at = @At("RETURN"), require = 1)
    private static void unbound$gpuNativeDensity(CallbackInfoReturnable<Boolean> result,
            @Local(argsOnly = true) Chunk target) {
        if (result.getReturnValueZ()) NativeGenerationProbe.generatedPrivate(
                GenerationContext.current().generator(), "gpu_native_density", target);
    }
}
