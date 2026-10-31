package dev.kyoki.unbound.review.mixin;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.render.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Actual post-frustum native render candidates, observed only by the opt-in benchmark. */
@Mixin(WorldRenderer.class)
public interface WorldRendererPerformanceAccess {
    @Accessor("chunkInfos") ObjectArrayList<?> unbound$visibleRenderChunks();
}
