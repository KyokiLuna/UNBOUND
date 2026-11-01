package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationDensityHashes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only the three immutable native record types measured recursively hashing during sampler binding. */
@Mixin(targets = {"net.minecraft.world.gen.densityfunction.DensityFunctionTypes$LinearOperation",
        "net.minecraft.world.gen.densityfunction.DensityFunctionTypes$UnaryOperation",
        "net.minecraft.util.math.Spline$Implementation"})
public abstract class NativeDensityRecordHashMixin {
    @Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
    private void unbound$reuseExactHash(CallbackInfoReturnable<Integer> result) {
        long cached = GenerationDensityHashes.cached(this);
        if (cached != 0) result.setReturnValue((int)cached);
    }

    @Inject(method = "hashCode", at = @At("RETURN"))
    private void unbound$rememberNativeHash(CallbackInfoReturnable<Integer> result) {
        GenerationDensityHashes.remember(this, result.getReturnValueI());
    }
}
