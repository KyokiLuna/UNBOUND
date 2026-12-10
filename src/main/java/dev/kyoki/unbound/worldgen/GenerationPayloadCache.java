package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/** Byte- and entry-bounded immutable stage payloads; native work and weighing never hold its monitor. */
final class GenerationPayloadCache<K, T> {
    private record Cached<T>(T payload, long bytes, boolean unbacked) { }
    private final int maximumEntries;
    private final long maximumBytes;
    private final long entryOverhead;
    private final ToLongFunction<? super T> weigh;
    private final Map<K, Cached<T>> values = new LinkedHashMap<>(16, .75f, true);
    private long retained;

    GenerationPayloadCache(int maximumEntries, long maximumBytes, ToLongFunction<? super T> weigh) {
        this(maximumEntries, maximumBytes, entryBytes(0), weigh);
    }

    GenerationPayloadCache(int maximumEntries, long maximumBytes, long entryOverhead, ToLongFunction<? super T> weigh) {
        if (maximumEntries < 1 || maximumBytes < 0 || entryOverhead < 0)
            throw new IllegalArgumentException("Invalid stage payload cache capacity");
        this.maximumEntries = maximumEntries;
        this.maximumBytes = maximumBytes;
        this.entryOverhead = entryOverhead;
        this.weigh = Objects.requireNonNull(weigh);
    }

    synchronized T get(K key) { var value = values.get(key); return value == null ? null : value.payload(); }

    void put(K key, T payload) {
        Objects.requireNonNull(key);
        long bytes = accountedBytes(payload);
        synchronized (this) { publish(key, payload, bytes); }
    }

    /**
     * Tries to retain one exact stage result. A result without committed backing is
     * evictable only when its demand pin is absent. False leaves the cache unchanged.
     * The caller may write through the incoming result and return it uncached.
     *
     * <p>Compute the incoming payload's accounted bytes before acquiring the demand
     * lock. The caller holds that lock across this call. The cache takes its own
     * monitor second and never weighs the payload here. The predicate
     * only reads demand state under the caller's lock. It must not enter a cache or
     * run native code or storage operations. Cache reads take only the cache monitor.
     *
     * <p>All publications to a lease-managed cache use this operation. The ordinary
     * put policy is for caches whose values are always eligible for eviction.
     */
    boolean tryAdmit(K key, T payload, long bytes, Predicate<? super K> retainUnbacked, boolean backed) {
        Objects.requireNonNull(key);
        Objects.requireNonNull(payload);
        Objects.requireNonNull(retainUnbacked);
        if (bytes < entryOverhead) throw new IllegalArgumentException("Missing accounted stage entry weight");
        if (bytes > maximumBytes) return false;
        synchronized (this) {
            Cached<T> previous = null;
            if (values.containsKey(key)) {
                // LinkedHashMap.get would change the LRU order on a rejected admission.
                for (var entry : values.entrySet()) {
                    if (entry.getKey().equals(key)) { previous = entry.getValue(); break; }
                }
            }
            int remainingEntries = values.size() - (previous == null ? 0 : 1);
            long remainingBytes = retained - (previous == null ? 0 : previous.bytes());
            if (remainingEntries >= maximumEntries || remainingBytes > maximumBytes - bytes) {
                var victims = new ArrayList<K>();
                for (var entry : values.entrySet()) {
                    K victimKey = entry.getKey();
                    if (victimKey.equals(key)) continue;
                    var victim = entry.getValue();
                    if (victim.unbacked() && retainUnbacked.test(victimKey)) continue;
                    victims.add(victimKey);
                    remainingEntries--;
                    remainingBytes -= victim.bytes();
                    if (remainingEntries < maximumEntries && remainingBytes <= maximumBytes - bytes) break;
                }
                if (remainingEntries >= maximumEntries || remainingBytes > maximumBytes - bytes) return false;
                for (K victim : victims) values.remove(victim);
            }
            if (previous != null) values.remove(key);
            values.put(key, new Cached<>(payload, bytes, !backed));
            retained = remainingBytes + bytes;
            return true;
        }
    }

    long accountedBytes(T payload) {
        Objects.requireNonNull(payload);
        long payloadBytes = weigh.applyAsLong(payload);
        if (payloadBytes < 0) throw new IllegalArgumentException("Negative stage payload weight");
        return StructureMetadata.retainedSum(entryOverhead, payloadBytes);
    }

    private void publish(K key, T payload, long bytes) {
        var previous = values.remove(key);
        if (previous != null) retained -= previous.bytes();
        if (bytes > maximumBytes) return; // Oversized results still belong to their active caller.
        var eldest = values.entrySet().iterator();
        while (!values.isEmpty() && (values.size() >= maximumEntries || retained > maximumBytes - bytes)) {
            var evicted = eldest.next(); retained -= evicted.getValue().bytes(); eldest.remove();
        }
        values.put(key, new Cached<>(payload, bytes, false)); retained += bytes;
    }

    // Boxed key, map entry/table share and Cached wrapper, conservatively rounded upward.
    static long entryBytes(long payloadBytes) { return StructureMetadata.retainedSum(256, payloadBytes); }
    synchronized int size() { return values.size(); }
    synchronized long retainedBytes() { return retained; }
}
