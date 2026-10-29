package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.CanonicalAquifer;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.RandomSplitter;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.noise.NoiseRouter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AquiferSampler.class)
public interface CanonicalAquiferFactoryMixin {
    @Inject(method = "aquifer", at = @At("HEAD"), cancellable = true)
    private static void unbound$canonicalLattice(ChunkNoiseSampler sampler, ChunkPos pos, NoiseRouter router, RandomSplitter random,
            int minimumY, int height, AquiferSampler.FluidLevelSampler ignored, CallbackInfoReturnable<AquiferSampler> cir) {
        GenerationContext context = GenerationContext.current();
        if (context == null || context.canonicalY() || context.yOffset() == 0) return;
        int canonicalMinimum = context.logicalFromPhysicalY(minimumY);
        AquiferSampler nativeSampler = context.withCanonicalY(() -> AquiferSampler.aquifer(sampler, pos, router, random, canonicalMinimum,
                height, CanonicalAquifer.fluids(context.generator().settings().value())));
        cir.setReturnValue(CanonicalAquifer.wrap(context, nativeSampler));
    }
}
