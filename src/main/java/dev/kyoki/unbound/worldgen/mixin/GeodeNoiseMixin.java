package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.FeatureNoise;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.gen.feature.GeodeFeature;
import net.minecraft.world.gen.feature.GeodeFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** GeodeFeature.java:60-61,109: configured world seed/parameters, sampled at integral BlockPos coordinates. */
@Mixin(GeodeFeature.class)
public abstract class GeodeNoiseMixin {
    @Redirect(method = "generate", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/noise/DoublePerlinNoiseSampler;sample(DDD)D"))
    private double unbound$logicalGeodeNoise(DoublePerlinNoiseSampler noise, double x, double y, double z,
                                            FeatureContext<GeodeFeatureConfig> feature) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return noise.sample(x, y, z);
        BlockPos pos = new BlockPos(Math.toIntExact(Math.round(x)), Math.toIntExact(Math.round(y)), Math.toIntExact(Math.round(z)));
        return FeatureNoise.sample(context, feature.getWorld().getSeed(), noise.copy(), pos, 1, false);
    }
}
