package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.CanonicalAquifer;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(AquiferSampler.Impl.class)
public abstract class CanonicalAquiferSurfaceMixin {
    @Redirect(method = "getFluidLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/chunk/ChunkNoiseSampler;estimateSurfaceHeight(II)I"))
    private int unbound$canonicalSurface(ChunkNoiseSampler sampler, int x, int z) {
        GenerationContext context = GenerationContext.current();
        return context != null && context.canonicalY() ? CanonicalAquifer.surfaceHeight(context, sampler, x, z) : sampler.estimateSurfaceHeight(x, z);
    }
}
