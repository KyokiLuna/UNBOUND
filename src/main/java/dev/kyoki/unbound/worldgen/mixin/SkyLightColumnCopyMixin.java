package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightColumns;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SkyLightStorage.Data.class)
abstract class SkyLightColumnCopyMixin {
    @Inject(method = "copy()Lnet/minecraft/world/chunk/light/SkyLightStorage$Data;", at = @At("RETURN"))
    private void unbound$copyColumns(CallbackInfoReturnable<SkyLightStorage.Data> result) {
        GenerationLightColumns.copied(this, result.getReturnValue());
    }
}
