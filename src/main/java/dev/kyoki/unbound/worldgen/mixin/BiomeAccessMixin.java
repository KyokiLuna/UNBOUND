package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BiomeJitterSeeds;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.RuntimeBiomeAccess;
import net.minecraft.world.biome.source.BiomeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The biome Voronoi jitter is position-seeded independently from the climate noise. */
@Mixin(BiomeAccess.class)
public abstract class BiomeAccessMixin {
    @Shadow @Final private BiomeAccess.Storage storage;

    @Shadow private static double method_38106(long seed, int x, int y, int z, double dx, double dy, double dz) {
        throw new AssertionError("Mixin shadow");
    }

    @Redirect(method = "getBiome", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/source/BiomeAccess;method_38106(JIIIDDD)D"))
    private double unbound$logicalJitter(long seed, int x, int y, int z, double dx, double dy, double dz) {
        GenerationContext context = RuntimeBiomeAccess.context(storage);
        return context == null ? method_38106(seed, x, y, z, dx, dy, dz)
                : BiomeJitterSeeds.distance(context, seed, x, y, z, dx, dy, dz);
    }
}
