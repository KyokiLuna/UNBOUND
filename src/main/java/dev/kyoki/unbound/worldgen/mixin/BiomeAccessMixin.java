package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.SeedMixer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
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
        long mixed = context.seed(seed, 0x42494f4d4546555aL, Math.multiplyExact(x, 4), Math.multiplyExact(y, 4), Math.multiplyExact(z, 4));
        double a = unbound$fuzz(mixed);
        mixed = SeedMixer.mixSeed(mixed, seed);
        double b = unbound$fuzz(mixed);
        mixed = SeedMixer.mixSeed(mixed, seed);
        double c = unbound$fuzz(mixed);
        cir.setReturnValue(MathHelper.square(dx + a) + MathHelper.square(dy + b) + MathHelper.square(dz + c));
    }

    @Unique private static double unbound$fuzz(long seed) { return ((double)Math.floorMod(seed >> 24, 1024) / 1024.0 - 0.5) * 0.9; }
}
