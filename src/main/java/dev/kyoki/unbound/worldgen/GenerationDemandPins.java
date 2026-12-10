package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;
import net.minecraft.util.math.ChunkPos;

/** Active native generation attempts protect their reachable private source results. */
final class GenerationDemandPins {
    private static final int BUCKET_SIZE = 32;
    // From private LIGHT/SPAWN: one MERGED neighbor, up to eight metadata
    // owners, up to eight raw neighbors, then one actual carver BIOMES neighbor.
    static final int BIOME_REACH = 18;
    static final int CARVERS_REACH = 17;
    static final int MERGED_REACH = 1;
    private final Long2ObjectOpenHashMap<Long2IntOpenHashMap> buckets = new Long2ObjectOpenHashMap<>();

    synchronized Pin open(long holderPosition) {
        long bucket = bucket(holderPosition);
        buckets.computeIfAbsent(bucket, ignored -> new Long2IntOpenHashMap()).addTo(holderPosition, 1);
        return new Pin(bucket, holderPosition);
    }

    /** Publish eagerly only when an active native attempt cannot retain the unbacked value. */
    <T> void publish(GenerationPayloadCache<Long, T> cache, long key, T payload, int reach, Consumer<T> spill) {
        publish(cache, key, payload, Long::longValue, reach, spill);
    }

    <K, T, V extends T> void publish(GenerationPayloadCache<K, T> cache, K key, V payload,
                                     ToLongFunction<? super K> column, int reach, Consumer<V> spill) {
        long bytes = cache.accountedBytes(payload);
        if (admit(cache, key, payload, bytes, column, reach, false)) return;
        spill.accept(payload);
        admit(cache, key, payload, bytes, column, reach, true);
    }

    <T> void retainBacked(GenerationPayloadCache<Long, T> cache, long key, T payload, int reach) {
        retainEvictable(cache, key, payload, Long::longValue, reach);
    }

    /** Backed values and disposable LIGHT may be evicted while a generation attempt is active. */
    <K, T> void retainEvictable(GenerationPayloadCache<K, T> cache, K key, T payload,
                                 ToLongFunction<? super K> column, int reach) {
        long bytes = cache.accountedBytes(payload);
        admit(cache, key, payload, bytes, column, reach, true);
    }

    /** Pin registration and resident admission share this monitor. The cache never acquires it itself. */
    private synchronized <K, T> boolean admit(GenerationPayloadCache<K, T> cache, K key, T payload, long bytes,
                                               ToLongFunction<? super K> column, int reach, boolean backed) {
        if (!backed && !covers(column.applyAsLong(key), reach)) return false;
        return cache.tryAdmit(key, payload, bytes, candidate -> covers(column.applyAsLong(candidate), reach), backed);
    }

    /** The caller holds this object's monitor. Only nearby active native holders are candidates. */
    private boolean covers(long key, int reach) {
        int x = ChunkPos.getPackedX(key), z = ChunkPos.getPackedZ(key);
        int firstX = (int) Math.floorDiv((long) x - reach, BUCKET_SIZE);
        int lastX = (int) Math.floorDiv((long) x + reach, BUCKET_SIZE);
        int firstZ = (int) Math.floorDiv((long) z - reach, BUCKET_SIZE);
        int lastZ = (int) Math.floorDiv((long) z + reach, BUCKET_SIZE);
        for (int bz = firstZ; bz <= lastZ; bz++) {
            for (int bx = firstX; bx <= lastX; bx++) {
                var holders = buckets.get(ChunkPos.toLong(bx, bz));
                if (holders == null) continue;
                var positions = holders.keySet().iterator();
                while (positions.hasNext()) {
                    long holder = positions.nextLong();
                    if (Math.abs((long) x - ChunkPos.getPackedX(holder)) <= reach
                            && Math.abs((long) z - ChunkPos.getPackedZ(holder)) <= reach) return true;
                }
            }
        }
        return false;
    }

    private static long bucket(long key) {
        return ChunkPos.toLong(Math.floorDiv(ChunkPos.getPackedX(key), BUCKET_SIZE),
                Math.floorDiv(ChunkPos.getPackedZ(key), BUCKET_SIZE));
    }

    final class Pin implements AutoCloseable {
        private final long bucket, position;
        private boolean open = true;

        private Pin(long bucket, long position) {
            this.bucket = bucket;
            this.position = position;
        }

        @Override public void close() {
            synchronized (GenerationDemandPins.this) {
                if (!open) return;
                open = false;
                var positions = buckets.get(bucket);
                int previous = positions.addTo(position, -1);
                if (previous == 1) positions.remove(position);
                if (positions.isEmpty()) buckets.remove(bucket);
            }
        }
    }
}
