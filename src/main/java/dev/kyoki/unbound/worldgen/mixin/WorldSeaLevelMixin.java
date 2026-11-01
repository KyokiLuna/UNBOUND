package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.WorldSeaLevel;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
public abstract class WorldSeaLevelMixin {
    @Inject(method = "getSeaLevel", at = @At("RETURN"), cancellable = true)
    private void unbound$currentSeaPlane(CallbackInfoReturnable<Integer> result) {
        result.setReturnValue(WorldSeaLevel.view((World)(Object)this, result.getReturnValue()));
    }
}
