package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.EndFeatureProjection;
import dev.kyoki.unbound.worldgen.BedrockPolicy;
import net.minecraft.block.BlockState;
import net.minecraft.world.ModifiableWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.FeatureConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Feature.class)
public abstract class EndFeatureMixin {
    @Inject(method = "generateIfValid", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalEndDescription(FeatureConfig config, StructureWorldAccess world, ChunkGenerator generator, Random random,
            BlockPos origin, CallbackInfoReturnable<Boolean> result) {
        Boolean projected = EndFeatureProjection.generate((Feature<?>)(Object)this, config, world, generator, random, origin);
        if (projected != null) result.setReturnValue(projected);
    }
    @Redirect(method = "setBlockState", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/ModifiableWorld;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"), require = 1, expect = 1)
    private boolean unbound$breakableFeatureMaterial(ModifiableWorld world, BlockPos pos, BlockState state, int flags) {
        return world.setBlockState(pos, BedrockPolicy.featureState(world, state), flags);
    }
}
