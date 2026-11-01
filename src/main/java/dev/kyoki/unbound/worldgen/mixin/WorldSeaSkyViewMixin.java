package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.WorldSeaLevel;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldView.class)
public interface WorldSeaSkyViewMixin {
    @Inject(method = "isSkyVisibleAllowingSea", at = @At("HEAD"), cancellable = true)
    private void unbound$boundedSeaSky(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        Boolean visible = WorldSeaLevel.skyVisibleAllowingSea((WorldView)this, pos);
        if (visible != null) result.setReturnValue(visible);
    }
}
