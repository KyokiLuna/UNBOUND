package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightColumns;
import net.minecraft.server.world.ServerChunkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerChunkManager.class)
abstract class LightColumnOwnerMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void unbound$initializeLightColumns(CallbackInfo ci) {
        GenerationLightColumns.initialize((ServerChunkManager)(Object)this);
    }
}
