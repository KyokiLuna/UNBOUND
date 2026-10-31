package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BiomeJitterSeeds;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.world.biome.source.BiomeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The biome Voronoi jitter is position-seeded independently from the climate noise. */
@Mixin(BiomeAccess.class)
public abstract class BiomeAccessMixin {
    @Inject(method = "method_38106", at = @At("HEAD"), cancellable = true)
    private static void unbound$logicalJitter(long seed, int x, int y, int z, double dx, double dy, double dz, CallbackInfoReturnable<Double> cir) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return;
        cir.setReturnValue(BiomeJitterSeeds.distance(context, seed, x, y, z, dx, dy, dz));
    }
}
