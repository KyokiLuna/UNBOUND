package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.world.gen.HeightContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Height providers retain the complete source band before writes are clipped to the physical window. */
@Mixin(HeightContext.class)
public abstract class GenerationHeightContextMixin {
    @Inject(method = "getMinY", at = @At("HEAD"), cancellable = true)
    private void unbound$sourceBottom(CallbackInfoReturnable<Integer> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(context.generator().settings().value().generationShapeConfig().minimumY()
                - (context.canonicalY() ? 0 : context.yOffset()));
    }

    @Inject(method = "getHeight", at = @At("HEAD"), cancellable = true)
    private void unbound$sourceHeight(CallbackInfoReturnable<Integer> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(context.generator().settings().value().generationShapeConfig().height());
    }
}
