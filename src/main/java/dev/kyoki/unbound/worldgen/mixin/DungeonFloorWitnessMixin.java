package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.worldgen.FeatureIsolation;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.DungeonFeature;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DungeonFeature.class)
abstract class DungeonFloorWitnessMixin {
    @Inject(method = "generate(Lnet/minecraft/world/gen/feature/util/FeatureContext;)Z",
            at = @At(value = "CONSTANT", args = "intValue=0", ordinal = 0),
            slice = @Slice(
                    from = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/random/Random;nextInt(I)I", ordinal = 1),
                    to = @At(value = "INVOKE", target = "Lnet/minecraft/world/StructureWorldAccess;getBlockState(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;", ordinal = 0)),
            cancellable = true, require = 1, expect = 1, allow = 1)
    private void unbound$probeDungeonFloor(FeatureContext<DefaultFeatureConfig> placement,
            CallbackInfoReturnable<Boolean> result, @Local(index = 9) int radiusX, @Local(index = 14) int radiusZ) {
        // Both native radii are already chosen. The next branch rejects a non-solid floor
        // before any additional native randomness, placement or block entity creation.
        if (((Object) this).getClass() == DungeonFeature.class
                && FeatureIsolation.hasDungeonFloorRejection(placement, radiusX, radiusZ))
            result.setReturnValue(false);
    }
}
