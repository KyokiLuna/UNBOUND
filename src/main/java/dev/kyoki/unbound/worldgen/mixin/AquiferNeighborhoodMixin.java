package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.AquiferNeighborhood;
import net.minecraft.block.BlockState;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ChunkNoiseSampler.class)
public abstract class AquiferNeighborhoodMixin {
    @Shadow @Final int horizontalCellBlockCount;
    @Shadow boolean isInInterpolationLoop;
    @Unique private AquiferNeighborhood unbound$aquiferNeighborhood;

    // The sole call lives in the constructor's synthetic native ChainedBlockSource lambda.
    // CARVERS invokes AquiferSampler directly and therefore always retains its original path.
    @Redirect(method = "*", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/AquiferSampler;apply(Lnet/minecraft/world/gen/densityfunction/DensityFunction$NoisePos;D)Lnet/minecraft/block/BlockState;"),
            require = 1, expect = 1, allow = 1)
    private BlockState unbound$reuseHorizontalCenters(AquiferSampler aquifer, DensityFunction.NoisePos pos,
            double density) {
        if (density > 0.0 || ((Object)this).getClass() != ChunkNoiseSampler.class || aquifer.getClass() != AquiferSampler.Impl.class
                || pos != (Object)this || !isInInterpolationLoop || horizontalCellBlockCount != 4
                || !((AquiferNeighborhood.Source)this).unbound$nativeAquiferOwner()
                || !(aquifer instanceof AquiferNeighborhood.Native access)) return aquifer.apply(pos, density);
        var cache = unbound$aquiferNeighborhood;
        if (cache == null) unbound$aquiferNeighborhood = cache = new AquiferNeighborhood();
        if (!cache.begin()) return aquifer.apply(pos, density);
        try {
            int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
            if (cache.ready(x, y, z)) return cache.apply(access, pos, density);
            BlockState result = aquifer.apply(pos, density);
            cache.warm(access, x, y, z);
            return result;
        } finally { cache.end(); }
    }
}
