package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.random.CheckedRandom;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CheckedRandom.Splitter.class)
public abstract class CheckedSplitterMixin {
    @Shadow @Final private long seed;

    @Inject(method = "split(III)Lnet/minecraft/util/math/random/Random;", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalSplit(int x, int y, int z, CallbackInfoReturnable<Random> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(new CheckedRandom(context.seed(seed, 0x434845434b4544L, x, y, z)));
    }
}
