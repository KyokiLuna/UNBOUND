package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightRestore;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Preserve the native light executor while restricting restored block-edge work to its own light component. */
@Mixin(ServerLightingProvider.class)
public abstract class BlockLightTaskMixin {
    @ModifyArg(method = "checkBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerLightingProvider;enqueue(IILnet/minecraft/server/world/ServerLightingProvider$Stage;Ljava/lang/Runnable;)V"), index = 3)
    private Runnable unbound$restoredBlockEdge(Runnable nativeTask) {
        return GenerationLightRestore.blockTask((LightingProvider)(Object)this, nativeTask);
    }
}
