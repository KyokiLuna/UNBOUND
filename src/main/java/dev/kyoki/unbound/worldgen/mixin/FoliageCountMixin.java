package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.SimplexNoise;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.OctaveSimplexNoiseSampler;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.placementmodifier.NoiseBasedCountPlacementModifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(NoiseBasedCountPlacementModifier.class)
public abstract class FoliageCountMixin {
    @Shadow @Final private double noiseFactor;
    @Redirect(method = "getCount", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/noise/OctaveSimplexNoiseSampler;sample(DDZ)D"))
    private double unbound$logicalFoliage(OctaveSimplexNoiseSampler sampler, double x, double z, boolean origin, Random random, BlockPos pos) {
        GenerationContext context = GenerationContext.current();
        return context == null ? sampler.sample(x, z, origin) : SimplexNoise.sample(context, SimplexNoise.FOLIAGE, pos.getX(), pos.getZ(), 1.0 / noiseFactor, origin);
    }
}
