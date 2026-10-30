package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.EndFeatureProjection;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.FeatureConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Feature.class)
public abstract class EndFeatureMixin {
    @Inject(method = "generateIfValid", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalEndDescription(FeatureConfig config, StructureWorldAccess world, ChunkGenerator generator, Random random,
            BlockPos origin, CallbackInfoReturnable<Boolean> result) {
        Boolean projected = EndFeatureProjection.generate((Feature<?>)(Object)this, config, world, generator, random, origin);
        if (projected != null) result.setReturnValue(projected);
    }
}
