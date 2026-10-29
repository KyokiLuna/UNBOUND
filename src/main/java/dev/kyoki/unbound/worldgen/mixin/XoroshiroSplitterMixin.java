package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Xoroshiro128PlusPlusRandom.Splitter.class)
public abstract class XoroshiroSplitterMixin {
    @Shadow @Final private long seedLo;
    @Shadow @Final private long seedHi;

    @Inject(method = "split(III)Lnet/minecraft/util/math/random/Random;", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalSplit(int x, int y, int z, CallbackInfoReturnable<Random> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null) cir.setReturnValue(new Xoroshiro128PlusPlusRandom(context.seed(seedLo, 0x584f524f534849L, x, y, z), seedHi));
    }
}
