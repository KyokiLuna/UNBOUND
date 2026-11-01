package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.AquiferNeighborhood;
import dev.kyoki.unbound.worldgen.GenerationBiomeSampler;
import dev.kyoki.unbound.worldgen.GenerationDensityHashes;
import dev.kyoki.unbound.worldgen.GenerationQuartCache;
import java.util.List;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.noise.NoiseRouter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ChunkNoiseSampler.class)
public abstract class ChunkNoiseSamplerClimateMixin implements AquiferNeighborhood.Source {
    @Unique private GenerationDensityHashes.Memo unbound$densityHashes;

    @Override public boolean unbound$nativeAquiferOwner() {
        return unbound$densityHashes != null && unbound$densityHashes.nativeOwner();
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/noise/NoiseRouter;apply(Lnet/minecraft/world/gen/densityfunction/DensityFunction$DensityFunctionVisitor;)Lnet/minecraft/world/gen/noise/NoiseRouter;"))
    private NoiseRouter unbound$biomeGraphsOnly(NoiseRouter router, DensityFunction.DensityFunctionVisitor visitor) {
        unbound$densityHashes = GenerationDensityHashes.capture(router);
        return unbound$densityHashes == null ? GenerationDensityHashes.unscoped(() -> GenerationBiomeSampler.bind(router, visitor))
                : unbound$densityHashes.call(router, () -> GenerationBiomeSampler.bind(router, visitor));
    }

    @Redirect(method = "createMultiNoiseSampler", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/densityfunction/DensityFunction;apply(Lnet/minecraft/world/gen/densityfunction/DensityFunction$DensityFunctionVisitor;)Lnet/minecraft/world/gen/densityfunction/DensityFunction;"))
    private DensityFunction unbound$climateHashes(DensityFunction function, DensityFunction.DensityFunctionVisitor visitor,
            NoiseRouter router, List<MultiNoiseUtil.NoiseHypercube> spawnTarget) {
        return unbound$densityHashes == null || !unbound$densityHashes.nativeOwner()
                || ((Object)this).getClass() != ChunkNoiseSampler.class
                ? GenerationDensityHashes.unscoped(() -> function.apply(visitor))
                : unbound$densityHashes.call(router, () -> GenerationQuartCache.bind(function, visitor, router));
    }
}
