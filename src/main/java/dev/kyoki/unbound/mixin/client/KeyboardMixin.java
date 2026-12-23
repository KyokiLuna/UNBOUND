package dev.kyoki.unbound.mixin.client;

import dev.kyoki.unbound.client.UnboundClient;
import net.minecraft.client.Keyboard;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Keyboard.class)
abstract class KeyboardMixin {
    @Shadow @Final private MinecraftClient client;

    // After vanilla's crash-key, reduced-debug and connection checks, before its success message.
    @Inject(method = "processF3", at = @At(value = "CONSTANT", args = "stringValue=debug.copy_location.message"),
            cancellable = true)
    private void unbound$copyLogicalPosition(int key, CallbackInfoReturnable<Boolean> result) {
        if (UnboundClient.copyLogicalPosition(client)) result.setReturnValue(true);
    }
}
