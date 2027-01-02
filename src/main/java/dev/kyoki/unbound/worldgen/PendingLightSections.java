package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.LightStorage;

/** One native pending table and its original synchronized public view. */
public final class PendingLightSections {
    private final Long2ObjectMap<ChunkNibbleArray> table;
    private final Long2ObjectMap<ChunkNibbleArray> queue;

    public PendingLightSections(Long2ObjectMap<ChunkNibbleArray> table) {
        this.table = table;
        this.queue = Long2ObjectMaps.synchronize(table);
    }

    public Long2ObjectMap<ChunkNibbleArray> queue() {
        return queue;
    }

    /** Only updateLight consumes entries immediately, including removal before next(). */
    public ObjectIterator<Long2ObjectMap.Entry<ChunkNibbleArray>> cursor(
            LightStorage<?> storage, Long2ObjectMap<ChunkNibbleArray> current) {
        if (current != queue || table.getClass() != Long2ObjectOpenHashMap.class
                || ((GenerationLightColumns.Access)storage.storage).unbound$columns() == null) {
            return Long2ObjectMaps.fastIterator(current);
        }
        // fastutil 8.5.9 synchronizes entry-set access but hides FastEntrySet.
        // Keep that monitor and the same writer-owned traversal. No entry escapes.
        synchronized (queue) {
            return Long2ObjectMaps.fastIterator(table);
        }
    }
}
