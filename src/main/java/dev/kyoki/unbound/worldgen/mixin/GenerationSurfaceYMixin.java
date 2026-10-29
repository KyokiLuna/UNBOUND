package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.random.RandomSplitter;
import net.minecraft.world.gen.surfacebuilder.SurfaceBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The few absolute-Y surface formulas remain in the canonical source band. */
@Mixin(SurfaceBuilder.class)
public abstract class GenerationSurfaceYMixin {
    @ModifyVariable(method = "getTerracottaBlock", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int unbound$sourceBandY(int y) {
        GenerationContext context = GenerationContext.current();
        return context == null ? y : context.sourceY(y);
    }

    @ModifyConstant(method = "placeBadlandsPillar", constant = @Constant(doubleValue = 64.0))
    private double unbound$physicalPillarBase(double y) {
        GenerationContext context = GenerationContext.current();
        return context == null ? y : y - context.yOffset();
    }

    @ModifyConstant(method = "placeIceberg", constant = @Constant(intValue = 63))
    private int unbound$physicalFrozenOcean(int y) {
        GenerationContext context = GenerationContext.current();
        return context == null ? y : y - context.yOffset();
    }

    @Redirect(method = {"sampleRunDepth", "placeIceberg"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/random/RandomSplitter;split(III)Lnet/minecraft/util/math/random/Random;"))
    private Random unbound$columnRandom(RandomSplitter splitter, int x, int y, int z) {
        GenerationContext context = GenerationContext.current();
        return context == null ? splitter.split(x, y, z) : context.withCanonicalY(() -> splitter.split(x, y, z));
    }
}
