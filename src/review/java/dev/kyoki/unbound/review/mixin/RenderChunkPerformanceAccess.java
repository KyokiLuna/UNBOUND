package dev.kyoki.unbound.review.mixin;

import net.minecraft.client.render.chunk.ChunkBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.render.WorldRenderer$ChunkInfo")
public interface RenderChunkPerformanceAccess {
    @Accessor("chunk") ChunkBuilder.BuiltChunk unbound$builtChunk();
}
