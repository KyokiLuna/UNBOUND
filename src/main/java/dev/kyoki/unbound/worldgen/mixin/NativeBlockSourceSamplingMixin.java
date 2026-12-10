package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeBlockSourceSampling;
import dev.kyoki.unbound.worldgen.NativeSolidCells;
import net.minecraft.block.BlockState;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Preserve native block-source order for every voxel outside a certified solid cell. */
@Mixin(ChunkNoiseSampler.class)
public abstract class NativeBlockSourceSamplingMixin {
    @Shadow @Final private ChunkNoiseSampler.BlockStateSampler blockStateSampler;

    @Redirect(method = "sampleBlockState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/ChunkNoiseSampler$BlockStateSampler;sample(Lnet/minecraft/world/gen/densityfunction/DensityFunction$NoisePos;)Lnet/minecraft/block/BlockState;"),
            require = 1, expect = 1, allow = 1)
    private BlockState unbound$sampleNativeChain(ChunkNoiseSampler.BlockStateSampler source, DensityFunction.NoisePos position) {
        if (source == blockStateSampler && ((NativeSolidCells.Emission)this).unbound$consumeSolidCell(position)) return null;
        return ((Object)this).getClass() == ChunkNoiseSampler.class
                ? NativeBlockSourceSampling.sample(source, position) : source.sample(position);
    }
}
