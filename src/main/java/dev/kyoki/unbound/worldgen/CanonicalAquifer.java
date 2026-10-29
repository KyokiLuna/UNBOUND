package dev.kyoki.unbound.worldgen;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** AquiferSampler.Impl's 12-block Y lattice is always evaluated in the bounded canonical vanilla band. */
public final class CanonicalAquifer {
    private CanonicalAquifer() { }

    public static AquiferSampler wrap(GenerationContext context, AquiferSampler delegate) {
        return new AquiferSampler() {
            @Override public BlockState apply(DensityFunction.NoisePos pos, double density) {
                int sourceY = context.logicalFromPhysicalY(pos.blockY());
                DensityFunction.NoisePos canonical = new DensityFunction.NoisePos() {
                    @Override public int blockX() { return pos.blockX(); }
                    @Override public int blockY() { return sourceY; }
                    @Override public int blockZ() { return pos.blockZ(); }
                    @Override public Blender getBlender() { return pos.getBlender(); }
                };
                return context.call(() -> context.withCanonicalY(() -> delegate.apply(canonical, density)));
            }
            @Override public boolean needsFluidTick() { return delegate.needsFluidTick(); }
        };
    }

    /** NoiseChunkGenerator.java:85-95: lava below min(-54, sea level), otherwise the configured default fluid. */
    public static AquiferSampler.FluidLevelSampler fluids(ChunkGeneratorSettings settings) {
        var lava = new AquiferSampler.FluidLevel(-54, Blocks.LAVA.getDefaultState());
        var water = new AquiferSampler.FluidLevel(settings.seaLevel(), settings.defaultFluid());
        return (x, y, z) -> y < Math.min(-54, settings.seaLevel()) ? lava : water;
    }

    public static int surfaceHeight(GenerationContext context, ChunkNoiseSampler sampler, int x, int z) {
        int physical = context.withPhysicalY(() -> sampler.estimateSurfaceHeight(x, z));
        return sourceSurfaceHeight(context, physical);
    }

    static int sourceSurfaceHeight(GenerationContext context, int physical) {
        return physical == Integer.MAX_VALUE ? physical : context.logicalFromPhysicalY(physical);
    }
}
