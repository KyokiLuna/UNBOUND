package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.world.gen.carver.CarvingMask;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A full-band carver may cross a clipped window; outside cells must never address a negative BitSet index. */
@Mixin(CarvingMask.class)
public abstract class GenerationCarvingMaskMixin {
    @Shadow @Final private int bottomY;
    @Unique private int unbound$topY = Integer.MAX_VALUE;

    @Inject(method = "<init>(II)V", at = @At("TAIL"))
    private void unbound$captureWindow(int height, int bottom, CallbackInfo ci) { unbound$topY = bottom + height; }

    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private void unbound$outsideAlreadyMasked(int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        if (GenerationContext.current() != null && (y < bottomY || y >= unbound$topY)) cir.setReturnValue(true);
    }

    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private void unbound$clipMaskWrite(int x, int y, int z, CallbackInfo ci) {
        if (GenerationContext.current() != null && (y < bottomY || y >= unbound$topY)) ci.cancel();
    }
}
