package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BiomeJitterSeeds;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.RuntimeBiomeAccess;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The biome Voronoi jitter is position-seeded independently from the climate noise. */
@Mixin(BiomeAccess.class)
public abstract class BiomeAccessMixin {
    @Shadow @Final private BiomeAccess.Storage storage;

    @Shadow @Final private long seed;

    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalJitter(BlockPos pos, CallbackInfoReturnable<RegistryEntry<Biome>> result) {
        GenerationContext context = RuntimeBiomeAccess.context(storage);
        if (context != null) result.setReturnValue(BiomeJitterSeeds.sample(context, storage, seed, pos));
    }
}
