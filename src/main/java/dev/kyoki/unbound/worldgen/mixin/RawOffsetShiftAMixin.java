package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.RawOffsetSamples;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "net.minecraft.world.gen.densityfunction.DensityFunctionTypes$ShiftA")
public abstract class RawOffsetShiftAMixin {
    @Shadow public abstract DensityFunction.Noise offsetNoise();

    @Redirect(method = "sample(Lnet/minecraft/world/gen/densityfunction/DensityFunction$NoisePos;)D", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/gen/densityfunction/DensityFunctionTypes$ShiftA;sample(DDD)D"))
    private double unbound$rawOffset(@Coerce Object offset, double x, double y, double z) {
        return RawOffsetSamples.offset(offsetNoise(), x, y, z);
    }
}
