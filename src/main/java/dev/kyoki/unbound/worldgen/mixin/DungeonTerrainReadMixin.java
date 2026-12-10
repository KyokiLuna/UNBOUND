package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.FeatureIsolation;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.DungeonFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DungeonFeature.class)
abstract class DungeonTerrainReadMixin {
    @WrapOperation(method = "generate(Lnet/minecraft/world/gen/feature/util/FeatureContext;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/StructureWorldAccess;getBlockState(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;", ordinal = 0),
            require = 1, expect = 1, allow = 1)
    private BlockState unbound$readValidationBlock(StructureWorldAccess world, BlockPos at, Operation<BlockState> original) {
        if (((Object)this).getClass() == DungeonFeature.class) {
            BlockState completed = FeatureIsolation.completedDungeonBlock(world, at);
            if (completed != null) return completed;
        }
        return original.call(world, at);
    }
}
