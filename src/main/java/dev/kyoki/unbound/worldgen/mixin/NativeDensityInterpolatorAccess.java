package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeInterpolation;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The native interpolation methods are package-private and contain only their original lerp assignments. */
@Mixin(ChunkNoiseSampler.DensityInterpolator.class)
public interface NativeDensityInterpolatorAccess extends NativeInterpolation.Interpolator {
    @Override @Invoker("interpolateX") void unbound$interpolateX(double delta);
    @Override @Invoker("interpolateY") void unbound$interpolateY(double delta);
    @Override @Invoker("interpolateZ") void unbound$interpolateZ(double delta);
}
