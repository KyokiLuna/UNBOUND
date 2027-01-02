package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.PendingLightSections;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.LightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LightStorage.class)
public abstract class PendingLightSectionsMixin {
    @Unique private PendingLightSections unbound$pending;

    @Redirect(method = "<init>", require = 1, allow = 1, at = @At(value = "INVOKE", remap = false,
            target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMaps;synchronize(Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;)Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;"))
    private Long2ObjectMap<ChunkNibbleArray> unbound$pendingQueue(Long2ObjectMap<ChunkNibbleArray> table) {
        unbound$pending = new PendingLightSections(table);
        return unbound$pending.queue();
    }

    @Redirect(method = "updateLight", require = 1, allow = 1, at = @At(value = "INVOKE", remap = false,
            target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMaps;fastIterator(Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;)Lit/unimi/dsi/fastutil/objects/ObjectIterator;"))
    private ObjectIterator<Long2ObjectMap.Entry<ChunkNibbleArray>> unbound$pendingCursor(
            Long2ObjectMap<ChunkNibbleArray> queue) {
        return unbound$pending.cursor((LightStorage<?>)(Object)this, queue);
    }
}
