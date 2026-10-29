package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.SimplexNoise;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.OctaveSimplexNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "net.minecraft.world.biome.Biome$TemperatureModifier$2")
public abstract class FrozenTemperatureMixin {
    @Redirect(method = "getModifiedTemperature", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/noise/OctaveSimplexNoiseSampler;sample(DDZ)D", ordinal = 0))
    private double unbound$frozen(OctaveSimplexNoiseSampler sampler, double x, double z, boolean origin, BlockPos pos, float temperature) {
        return unbound$sample(sampler, x, z, origin, pos, SimplexNoise.FROZEN_OCEAN, .05);
    }
    @Redirect(method = "getModifiedTemperature", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/noise/OctaveSimplexNoiseSampler;sample(DDZ)D", ordinal = 1))
    private double unbound$foliageA(OctaveSimplexNoiseSampler sampler, double x, double z, boolean origin, BlockPos pos, float temperature) {
        return unbound$sample(sampler, x, z, origin, pos, SimplexNoise.FOLIAGE, .2);
    }
    @Redirect(method = "getModifiedTemperature", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/noise/OctaveSimplexNoiseSampler;sample(DDZ)D", ordinal = 2))
    private double unbound$foliageB(OctaveSimplexNoiseSampler sampler, double x, double z, boolean origin, BlockPos pos, float temperature) {
        return unbound$sample(sampler, x, z, origin, pos, SimplexNoise.FOLIAGE, .09);
    }
    private static double unbound$sample(OctaveSimplexNoiseSampler sampler, double x, double z, boolean origin, BlockPos pos, long field, double scale) {
        GenerationContext context = GenerationContext.current();
        return context == null ? sampler.sample(x, z, origin) : SimplexNoise.sample(context, field, pos.getX(), pos.getZ(), scale, origin);
    }
}
