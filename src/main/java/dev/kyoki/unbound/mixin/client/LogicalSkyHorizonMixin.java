package dev.kyoki.unbound.mixin.client;

import dev.kyoki.unbound.client.UnboundClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.HeightLimitView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientWorld.Properties.class)
abstract class LogicalSkyHorizonMixin {
    @Inject(method = "getSkyDarknessHeight", at = @At("RETURN"), cancellable = true)
    private void unbound$logicalHorizon(HeightLimitView world, CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue(UnboundClient.skyHorizon(world, cir.getReturnValueD()));
    }
}
