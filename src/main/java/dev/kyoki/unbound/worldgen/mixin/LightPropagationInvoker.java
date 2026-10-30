package dev.kyoki.unbound.worldgen.mixin;

import net.minecraft.world.chunk.light.ChunkLightProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Native brightening entry point; the plain helper supplies the source level and propagation direction. */
@Mixin(ChunkLightProvider.class)
public interface LightPropagationInvoker {
    @Invoker("method_51566")
    void unbound$enqueueIncrease(long pos, long flags);
}
