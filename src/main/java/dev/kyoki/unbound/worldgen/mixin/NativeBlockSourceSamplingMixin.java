package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeBlockSourceSampling;
import net.minecraft.block.BlockState;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep the original sampler and callbacks; remove only the native chain's per-voxel iterator. */
@Mixin(ChunkNoiseSampler.class)
public abstract class NativeBlockSourceSamplingMixin {
    @Redirect(method = "sampleBlockState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/ChunkNoiseSampler$BlockStateSampler;sample(Lnet/minecraft/world/gen/densityfunction/DensityFunction$NoisePos;)Lnet/minecraft/block/BlockState;"),
            require = 1, expect = 1, allow = 1)
    private BlockState unbound$sampleNativeChain(ChunkNoiseSampler.BlockStateSampler source, DensityFunction.NoisePos position) {
        return ((Object)this).getClass() == ChunkNoiseSampler.class
                ? NativeBlockSourceSampling.sample(source, position) : source.sample(position);
    }
}
