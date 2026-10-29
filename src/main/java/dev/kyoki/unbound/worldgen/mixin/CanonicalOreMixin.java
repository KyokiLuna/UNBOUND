package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.CanonicalOre;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.random.RandomSplitter;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.OreVeinSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(OreVeinSampler.class)
public abstract class CanonicalOreMixin {
    @Redirect(method = "method_40547", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/densityfunction/DensityFunction$NoisePos;blockY()I"))
    private static int unbound$canonicalVeinHeight(DensityFunction.NoisePos pos) {
        return CanonicalOre.sourceY(GenerationContext.current(), pos);
    }

    @Redirect(method = "method_40547", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/random/RandomSplitter;split(III)Lnet/minecraft/util/math/random/Random;"))
    private static Random unbound$canonicalVeinSplit(RandomSplitter splitter, int x, int y, int z) {
        return CanonicalOre.split(GenerationContext.current(), splitter, x, y, z);
    }
}
