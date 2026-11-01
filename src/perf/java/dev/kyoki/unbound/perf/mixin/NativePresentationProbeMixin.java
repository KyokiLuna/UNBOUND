package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.perf.ParityPresentation;
import net.minecraft.client.util.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only endpoint after Window has returned from native glfwSwapBuffers. */
@Mixin(Window.class)
public abstract class NativePresentationProbeMixin {
    @Inject(method = "swapBuffers", at = @At("RETURN"))
    private void unbound$presented(CallbackInfo callback) { ParityPresentation.presented(); }
}
