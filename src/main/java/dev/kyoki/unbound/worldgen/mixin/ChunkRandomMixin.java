package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.random.ChunkRandom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla ChunkRandom: source-reviewed setPopulationSeed/setCarverSeed (1.20.1). */
@Mixin(ChunkRandom.class)
public abstract class ChunkRandomMixin {
    @Shadow public abstract void setSeed(long seed);

    @Inject(method = "setPopulationSeed", at = @At("HEAD"), cancellable = true)
    private void unbound$population(long sourceSeed, int x, int z, CallbackInfoReturnable<Long> cir) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return;
        long seed = context.columnSeed(sourceSeed, 0x504f50554c415445L, x, z);
        setSeed(seed);
        cir.setReturnValue(seed);
    }

    @Inject(method = "setCarverSeed", at = @At("HEAD"), cancellable = true)
    private void unbound$carver(long sourceSeed, int x, int z, CallbackInfo ci) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return;
        setSeed(context.columnSeed(sourceSeed, 0x434152564552L, Math.multiplyExact(x, 16), Math.multiplyExact(z, 16)));
        ci.cancel();
    }
}
