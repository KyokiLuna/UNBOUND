package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.world.gen.HeightContext;
import net.minecraft.world.gen.YOffset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Absolute anchors are source-band coordinates; relative anchors use the translated HeightContext. */
@Mixin(YOffset.Fixed.class)
public abstract class VerticalAnchorMixin {
    @Inject(method = "getY", at = @At("RETURN"), cancellable = true)
    private void unbound$translateAnchor(HeightContext heights, CallbackInfoReturnable<Integer> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null && !context.canonicalY()) cir.setReturnValue(cir.getReturnValueI() - context.yOffset());
    }
}
