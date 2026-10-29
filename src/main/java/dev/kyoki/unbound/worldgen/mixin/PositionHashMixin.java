package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Structure template processors use this hash directly, bypassing chunk random and positional splitters. */
@Mixin(MathHelper.class)
public abstract class PositionHashMixin {
    @Inject(method = "hashCode(III)J", at = @At("HEAD"), cancellable = true)
    private static void unbound$logicalPositionHash(int x, int y, int z, CallbackInfoReturnable<Long> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(context.seed(context.worldSeed(), 0x504f5348415348L, x, y, z));
    }
}
