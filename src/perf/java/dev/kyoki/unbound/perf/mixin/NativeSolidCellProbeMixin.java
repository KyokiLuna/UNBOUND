package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.NativeSolidCells;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Record the number of final cells certified before cache fill, once per native column. */
@Mixin(value = NativeSolidCells.Fill.class, remap = false)
abstract class NativeSolidCellProbeMixin {
    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void unbound$earlySolidCells(CallbackInfo result) {
        int count = ((NativeSolidCells.Fill)(Object)this).earlyCertifiedCells();
        var current = GenerationContext.current();
        if (current != null && count != 0) NativeGenerationProbe.countPrivate(
                current.generator(), "early_native_solid_cells", count);
    }
}
