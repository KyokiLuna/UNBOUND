package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.worldgen.GenerationWrites;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.ScatteredOreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ScatteredOreFeature.class)
abstract class ScatteredOreFeatureHostMixin {
    @WrapOperation(method = "generate(Lnet/minecraft/world/gen/feature/util/FeatureContext;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/StructureWorldAccess;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"),
            require = 1, expect = 1, allow = 1)
    private boolean unbound$recordOreHost(StructureWorldAccess world, BlockPos pos, BlockState state, int flags,
            Operation<Boolean> original, @Local BlockState observed, @Local OreFeatureConfig.Target target) {
        var recorder = GenerationWrites.checkingHosts();
        if (recorder == null) return original.call(world, pos, state, flags);
        var previous = recorder.enterOre(target.target, observed);
        try { return original.call(world, pos, state, flags); }
        finally { recorder.leaveOre(previous); }
    }
}
