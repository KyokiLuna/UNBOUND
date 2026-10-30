package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightRestore;
import net.minecraft.server.world.ServerLightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Run one captured restored-edge scan on the existing native PRE_UPDATE executor and chunk queue. */
@Mixin(ServerLightingProvider.class)
public abstract class BlockLightTaskMixin {
    @ModifyArg(method = "checkBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerLightingProvider;enqueue(IILnet/minecraft/server/world/ServerLightingProvider$Stage;Ljava/lang/Runnable;)V"), index = 3)
    private Runnable unbound$restoredBlockEdge(Runnable nativeTask) {
        return GenerationLightRestore.edgeTask(nativeTask);
    }
}
