package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.SuperflatTerrain;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.VoidStartPlatformFeature;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VoidStartPlatformFeature.class)
abstract class VoidPlatformMixin {
    @Inject(method = "generate", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalPlatform(FeatureContext<DefaultFeatureConfig> feature,
            CallbackInfoReturnable<Boolean> result) {
        if (SuperflatTerrain.projectPlatform(feature)) result.setReturnValue(true);
    }
}
