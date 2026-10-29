package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.util.math.ColumnPos;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native surface estimation scans the full canonical source column even when this window clips it. */
@Mixin(ChunkNoiseSampler.class)
public abstract class GenerationSurfaceEstimateMixin {
    @Shadow @Final private DensityFunction initialDensityWithoutJaggedness;
    @Shadow @Final private int verticalCellBlockCount;

    @Inject(method = "calculateSurfaceHeightEstimate", at = @At("HEAD"), cancellable = true)
    private void unbound$completeSourceColumn(long column, CallbackInfoReturnable<Integer> cir) {
        GenerationContext context = GenerationContext.current();
        if (context == null || context.yOffset() == 0) return;
        int result = context.withPhysicalY(() -> {
            var shape = context.generator().settings().value().generationShapeConfig();
            int bottom = shape.minimumY() - context.yOffset();
            for (int y = bottom + shape.height(); y >= bottom; y -= verticalCellBlockCount) {
                var pos = new DensityFunction.UnblendedNoisePos(ColumnPos.getX(column), y, ColumnPos.getZ(column));
                if (initialDensityWithoutJaggedness.sample(pos) > 0.390625) return y;
            }
            return Integer.MAX_VALUE;
        });
        cir.setReturnValue(result);
    }
}
