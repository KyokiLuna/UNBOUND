package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.AquiferNeighborhood;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Native methods retain all fluid/noise callbacks and lazy fluid-level initialization. */
@Mixin(targets = "net.minecraft.world.gen.chunk.AquiferSampler$Impl")
public abstract class AquiferNeighborhoodAccess implements AquiferNeighborhood.Native {
    @Shadow @Final private long[] blockPositions;
    @Shadow @Final private AquiferSampler.FluidLevelSampler fluidLevelSampler;
    @Shadow @Final private static double NEEDS_FLUID_TICK_DISTANCE_THRESHOLD;
    @Shadow private boolean needsFluidTick;
    @Shadow protected abstract int index(int x, int y, int z);
    @Shadow protected abstract AquiferSampler.FluidLevel getWaterLevel(long pos);
    @Shadow protected abstract double calculateDensity(DensityFunction.NoisePos pos, MutableDouble holder,
            AquiferSampler.FluidLevel a, AquiferSampler.FluidLevel b);

    @Override public long[] unbound$centers() { return blockPositions; }
    @Override public int unbound$index(int x, int y, int z) { return index(x, y, z); }
    @Override public AquiferSampler.FluidLevelSampler unbound$fluids() { return fluidLevelSampler; }
    @Override public AquiferSampler.FluidLevel unbound$water(long pos) { return getWaterLevel(pos); }
    @Override public double unbound$density(DensityFunction.NoisePos pos, MutableDouble holder,
            AquiferSampler.FluidLevel a, AquiferSampler.FluidLevel b) { return calculateDensity(pos, holder, a, b); }
    @Override public void unbound$fluidTick(boolean needed) { needsFluidTick = needed; }
    @Override public double unbound$tickThreshold() { return NEEDS_FLUID_TICK_DISTANCE_THRESHOLD; }
}
