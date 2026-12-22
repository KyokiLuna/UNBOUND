package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightQueue;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Install at writer construction, before any propagation tasks are submitted. */
@Mixin(ChunkLightProvider.class)
abstract class LightQueueMixin implements GenerationLightQueue.Access {
    @Shadow @Final @Mutable private LongArrayFIFOQueue field_44734;
    @Shadow @Final @Mutable private LongArrayFIFOQueue field_44735;

    @Override public void unbound$installLightQueues() {
        field_44734 = GenerationLightQueue.install(field_44734);
        field_44735 = GenerationLightQueue.install(field_44735);
    }
}
