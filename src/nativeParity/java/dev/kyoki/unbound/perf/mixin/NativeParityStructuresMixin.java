package dev.kyoki.unbound.perf.mixin;

import net.minecraft.world.gen.GeneratorOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** GameTest disables structures by default; both sides retain the existing identical structure policy. */
@Mixin(GeneratorOptions.class)
public abstract class NativeParityStructuresMixin {
    @Inject(method = "shouldGenerateStructures", at = @At("HEAD"), cancellable = true)
    private void unbound$structuresOn(CallbackInfoReturnable<Boolean> result) { result.setReturnValue(true); }
}
