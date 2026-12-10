package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.NativeCellInterpolation;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkNoiseSampler.DensityInterpolator.class)
abstract class NativeCellInterpolationMixin {
    // Yarn leaves the synthetic outer instance field in its intermediary name.
    @Shadow(remap = false) @Final ChunkNoiseSampler field_34622;
    @Shadow private double x0y0z0;
    @Shadow private double x1y0z0;
    @Shadow private double x0y1z0;
    @Shadow private double x1y1z0;
    @Shadow private double x0y0z1;
    @Shadow private double x1y0z1;
    @Shadow private double x0y1z1;
    @Shadow private double x1y1z1;

    @WrapOperation(method = "fill", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/densityfunction/DensityFunction$EachApplier;fill([DLnet/minecraft/world/gen/densityfunction/DensityFunction;)V"),
            require = 1, expect = 1, allow = 1)
    private void unbound$bulkCacheInterpolation(DensityFunction.EachApplier applier, double[] densities,
            DensityFunction callback, Operation<Void> original) {
        if (callback == (Object)this && NativeCellInterpolation.tryFill(field_34622, applier, callback,
                densities, x0y0z0, x1y0z0, x0y1z0, x1y1z0, x0y0z1, x1y0z1, x0y1z1, x1y1z1)) return;
        original.call(applier, densities, callback);
    }
}
