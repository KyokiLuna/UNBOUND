package dev.kyoki.unbound.gametest.mixin;

import net.minecraft.world.gen.GeneratorOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** TEST ONLY. The GameTest server creates its world with structure generation switched off; the rebase fixtures need real structure starts. */
@Mixin(GeneratorOptions.class)
public abstract class GeneratorOptionsMixin {
    @Inject(method = "shouldGenerateStructures", at = @At("HEAD"), cancellable = true)
    private void unbound$structuresOn(CallbackInfoReturnable<Boolean> cir) { cir.setReturnValue(true); }
}
