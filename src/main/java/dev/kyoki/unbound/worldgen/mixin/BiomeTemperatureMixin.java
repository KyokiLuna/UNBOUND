package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.RuntimeTemperature;
import dev.kyoki.unbound.worldgen.SimplexNoise;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.OctaveSimplexNoiseSampler;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Biome.class)
public abstract class BiomeTemperatureMixin implements RuntimeTemperature.NativeBiome {
    @Shadow private float computeTemperature(BlockPos pos) { throw new AssertionError(); }

    @Override public float unbound$computeTemperature(BlockPos pos) { return computeTemperature(pos); }

    // Biome instances and their physical-position cache are shared by dimensions and survive frame changes.
    @Inject(method = "getTemperature(Lnet/minecraft/util/math/BlockPos;)F", at = @At("HEAD"), cancellable = true)
    private void unbound$avoidPhysicalCache(BlockPos pos, CallbackInfoReturnable<Float> cir) {
        if (GenerationContext.current() != null) cir.setReturnValue(computeTemperature(pos));
    }

    @Redirect(method = "computeTemperature", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos;getY()I"))
    private int unbound$sourceTemperatureHeight(BlockPos pos) {
        GenerationContext context = GenerationContext.current();
        return context == null ? pos.getY() : context.sourceY(pos.getY());
    }

    @Redirect(method = "computeTemperature", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/noise/OctaveSimplexNoiseSampler;sample(DDZ)D"))
    private double unbound$logicalTemperature(OctaveSimplexNoiseSampler sampler, double x, double z, boolean origin, BlockPos pos) {
        GenerationContext context = GenerationContext.current();
        return context == null ? sampler.sample(x, z, origin) : SimplexNoise.sample(context, SimplexNoise.TEMPERATURE, pos.getX(), pos.getZ(), 1.0 / 8, origin);
    }
}
