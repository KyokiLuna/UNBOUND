package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import net.minecraft.world.chunk.light.BlockLightStorage;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.SkyLightStorage;
import net.minecraft.world.chunk.light.LightingProvider;

/**
 * Copy-on-write directory for tall server light snapshots. Each table contains
 * full section keys. The low column bits select a table, never identify a section.
 * Native LightStorage still copies individual nibble arrays on first edit.
 */
public final class GenerationLightColumns {
    public interface Access {
        void unbound$cacheWorkingSections();
        GenerationLightColumns unbound$columns();
        void unbound$installColumns(GenerationLightColumns columns);
    }

    private static final int COUNT = 256;
    private final Long2ObjectOpenHashMap<ChunkNibbleArray>[] tables;
    private final boolean[] writable = new boolean[COUNT];

    @SuppressWarnings("unchecked")
    private GenerationLightColumns() {
        tables = new Long2ObjectOpenHashMap[COUNT];
    }

    private GenerationLightColumns(GenerationLightColumns source) {
        tables = source.tables.clone();
        Arrays.fill(source.writable, false);
    }

    /** The server manager owns both providers by the end of construction. */
    public static void initialize(ServerChunkManager manager) {
        if (!(manager.getChunkGenerator() instanceof LogicalChunkGenerator)) return;
        configureWriters(manager.getLightingProvider(), true);
    }

    /** Short-lived canonical solves keep the native table. */
    static void configureWriters(LightingProvider provider, boolean shard) {
        for (LightType type : LightType.values()) {
            if (!(provider.get(type) instanceof ChunkLightProvider<?, ?> engine)) continue;
            var storage = engine.lightStorage;
            if (storage.getClass() == BlockLightStorage.class || storage.getClass() == SkyLightStorage.class) {
                ((GenerationLightQueue.Access) engine).unbound$installLightQueues();
                if (shard) enable(storage.storage);
                else cacheWorkingSections(storage.storage);
            }
        }
    }

    static void cacheWorkingSections(ChunkToNibbleArrayMap<?> map) {
        ((Access) map).unbound$cacheWorkingSections();
    }

    /** Writer-only second level after the two native entries. Never copied into published views. */
    public static final class WorkingSections {
        private final long[] keys = new long[256];
        private final ChunkNibbleArray[] values = new ChunkNibbleArray[256];

        private static int slot(long key) {
            // Adjacent sections within a five-column square occupy different slots.
            return (ChunkSectionPos.unpackX(key) * 5 + ChunkSectionPos.unpackZ(key)
                    + ChunkSectionPos.unpackY(key) * 25) & 255;
        }

        public ChunkNibbleArray get(long key, Long2ObjectOpenHashMap<ChunkNibbleArray> table) {
            int index = slot(key);
            ChunkNibbleArray value = values[index];
            if (value != null && keys[index] == key) return value;
            value = table.get(key);
            if (value != null) {
                keys[index] = key;
                values[index] = value;
            }
            return value;
        }

        public void invalidate(long key) {
            int index = slot(key);
            if (keys[index] == key) values[index] = null;
        }

        public void clear() {
            Arrays.fill(values, null);
        }
    }

    static void enable(ChunkToNibbleArrayMap<?> map) {
        Access access = (Access) map;
        access.unbound$installColumns(new GenerationLightColumns());
        if (access.unbound$columns() != null) cacheWorkingSections(map);
    }

    /** Called before native publication. No mutable table is shared across a later write. */
    public static void copied(Object source, Object result) {
        var columns = ((Access) source).unbound$columns();
        if (columns != null) ((Access) result).unbound$installColumns(new GenerationLightColumns(columns));
    }

    private static int index(long pos) {
        return (ChunkSectionPos.unpackX(pos) & 15) | ((ChunkSectionPos.unpackZ(pos) & 15) << 4);
    }

    public Long2ObjectOpenHashMap<ChunkNibbleArray> read(long pos, Long2ObjectOpenHashMap<ChunkNibbleArray> empty) {
        var table = tables[index(pos)];
        return table == null ? empty : table;
    }

    public Long2ObjectOpenHashMap<ChunkNibbleArray> write(long pos) {
        int slot = index(pos);
        var table = tables[slot];
        if (!writable[slot]) {
            tables[slot] = table = table == null ? new Long2ObjectOpenHashMap<>() : table.clone();
            writable[slot] = true;
        }
        return table;
    }
}
