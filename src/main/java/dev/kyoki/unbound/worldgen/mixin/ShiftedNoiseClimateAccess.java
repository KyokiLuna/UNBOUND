package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationQuartCache;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "net.minecraft.world.gen.densityfunction.DensityFunctionTypes$ShiftedNoise")
public abstract class ShiftedNoiseClimateAccess implements GenerationQuartCache.Shifted {
    @Shadow @Final private DensityFunction shiftX;
    @Shadow @Final private DensityFunction shiftY;
    @Shadow @Final private DensityFunction shiftZ;
    @Shadow @Final private double yScale;
    @Override public DensityFunction unbound$shiftX() { return shiftX; }
    @Override public DensityFunction unbound$shiftY() { return shiftY; }
    @Override public DensityFunction unbound$shiftZ() { return shiftZ; }
    @Override public double unbound$yScale() { return yScale; }
}
