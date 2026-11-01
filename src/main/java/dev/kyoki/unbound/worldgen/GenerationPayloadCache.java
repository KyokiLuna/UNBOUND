package dev.kyoki.unbound.worldgen;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToLongFunction;

/** Byte- and entry-bounded immutable stage payloads; native work and weighing never hold its monitor. */
final class GenerationPayloadCache<T> {
    private record Cached<T>(T payload, long bytes) { }
    private final int maximumEntries;
    private final long maximumBytes;
    private final ToLongFunction<? super T> weigh;
    private final Map<Long, Cached<T>> values = new LinkedHashMap<>(16, .75f, true);
    private long retained;

    GenerationPayloadCache(int maximumEntries, long maximumBytes, ToLongFunction<? super T> weigh) {
        if (maximumEntries < 1 || maximumBytes < 0) throw new IllegalArgumentException("Invalid stage payload cache capacity");
        this.maximumEntries = maximumEntries; this.maximumBytes = maximumBytes; this.weigh = Objects.requireNonNull(weigh);
    }

    synchronized T get(long key) { var value = values.get(key); return value == null ? null : value.payload(); }

    void put(long key, T payload) {
        Objects.requireNonNull(payload);
        long payloadBytes = weigh.applyAsLong(payload);
        if (payloadBytes < 0) throw new IllegalArgumentException("Negative stage payload weight");
        long bytes = entryBytes(payloadBytes);
        synchronized (this) { publish(key, payload, bytes); }
    }

    private void publish(long key, T payload, long bytes) {
        var previous = values.remove(key);
        if (previous != null) retained -= previous.bytes();
        if (bytes > maximumBytes) return; // Oversized results still belong to their active caller.
        var eldest = values.entrySet().iterator();
        while (!values.isEmpty() && (values.size() >= maximumEntries || retained > maximumBytes - bytes)) {
            var evicted = eldest.next(); retained -= evicted.getValue().bytes(); eldest.remove();
        }
        values.put(key, new Cached<>(payload, bytes)); retained += bytes;
    }

    // Boxed key, map entry/table share and Cached wrapper, conservatively rounded upward.
    static long entryBytes(long payloadBytes) { return StructureMetadata.retainedSum(256, payloadBytes); }
    synchronized int size() { return values.size(); }
    synchronized long retainedBytes() { return retained; }
}
