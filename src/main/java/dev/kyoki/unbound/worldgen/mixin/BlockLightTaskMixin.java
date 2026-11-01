package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightRestore;
import dev.kyoki.unbound.worldgen.GenerationLightBatch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.server.world.ServerLightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Run one captured restored-edge scan on the existing native PRE_UPDATE executor and chunk queue. */
@Mixin(ServerLightingProvider.class)
public abstract class BlockLightTaskMixin {
    // Pinned 1.20.1 invokes private runTasks only from tick and the 1000-task enqueue
    // trigger. Wrap the complete invocation so PRE/native solve/POST failures and nested
    // invocations always discard this invocation's pending bounds in finally.
    @WrapOperation(method = {"method_19505", "method_17313"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerLightingProvider;runTasks()V"), require = 2, expect = 2, allow = 2)
    private void unbound$nativeBatch(ServerLightingProvider receiver, Operation<Void> original) {
        GenerationLightBatch.run(receiver, () -> original.call(receiver));
    }

    @Inject(method = "runTasks", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/LightingProvider;doLightUpdates()I"))
    private void unbound$beforeNativeSolve(CallbackInfo ci) {
        GenerationLightBatch.flush((LightingProvider)(Object)this);
    }

    @ModifyArg(method = "checkBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerLightingProvider;enqueue(IILnet/minecraft/server/world/ServerLightingProvider$Stage;Ljava/lang/Runnable;)V"), index = 3)
    private Runnable unbound$restoredBlockEdge(Runnable nativeTask) {
        return GenerationLightRestore.edgeTask(nativeTask);
    }
}
