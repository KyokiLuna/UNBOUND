package dev.kyoki.unbound.worldgen;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;

/** Byte- and entry-bounded immutable stage payloads; native work and weighing never hold its monitor. */
final class GenerationPayloadCache<T> {
    private static final class Cached<T> {
        final T payload;
        final long bytes;
        final Consumer<T> spill;
        CompletableFuture<Void> pendingSpill;

        Cached(T payload, long bytes, Consumer<T> spill) {
            this.payload = payload;
            this.bytes = bytes;
            this.spill = spill;
        }
    }

    private record Eviction<T>(long key, Cached<T> victim) { }
    private final int maximumEntries;
    private final long maximumBytes;
    private final ToLongFunction<? super T> weigh;
    private final Map<Long, Cached<T>> values = new LinkedHashMap<>(16, .75f, true);
    private long retained;

    GenerationPayloadCache(int maximumEntries, long maximumBytes, ToLongFunction<? super T> weigh) {
        if (maximumEntries < 1 || maximumBytes < 0) throw new IllegalArgumentException("Invalid stage payload cache capacity");
        this.maximumEntries = maximumEntries; this.maximumBytes = maximumBytes; this.weigh = Objects.requireNonNull(weigh);
    }

    synchronized T get(long key) { var value = values.get(key); return value == null ? null : value.payload; }

    void put(long key, T payload) {
        put(key, payload, null);
    }

    /** The caller serializes builds for each exact key. Spill commits a victim without reentering this cache. */
    void put(long key, T payload, Consumer<T> spill) {
        Objects.requireNonNull(payload);
        long payloadBytes = weigh.applyAsLong(payload);
        if (payloadBytes < 0) throw new IllegalArgumentException("Negative stage payload weight");
        long bytes = entryBytes(payloadBytes);
        if (bytes > maximumBytes && spill != null) spill.accept(payload);
        while (true) {
            Eviction<T> eviction = null;
            CompletableFuture<Void> wait = null;
            synchronized (this) {
                var previous = values.get(key);
                if (previous != null && previous.pendingSpill != null) wait = previous.pendingSpill;
                else {
                    int replaced = previous == null ? 0 : 1;
                    long credit = previous == null ? 0 : previous.bytes;
                    if (bytes > maximumBytes) {
                        values.remove(key); retained -= credit; return;
                    }
                    var oldest = values.entrySet().iterator();
                    while (oldest.hasNext() && !fits(bytes, replaced, credit)) {
                        var candidate = oldest.next();
                        if (candidate.getKey() == key) continue;
                        var victim = candidate.getValue();
                        if (victim.pendingSpill != null) {
                            wait = victim.pendingSpill;
                        } else if (victim.spill == null) {
                            oldest.remove(); retained -= victim.bytes;
                        } else {
                            victim.pendingSpill = new CompletableFuture<>();
                            eviction = new Eviction<>(candidate.getKey(), victim);
                            break;
                        }
                    }
                    if (fits(bytes, replaced, credit)) {
                        values.put(key, new Cached<>(payload, bytes, spill)); retained += bytes - credit; return;
                    }
                }
            }
            if (eviction != null) spill(eviction);
            else Objects.requireNonNull(wait, "A full stage cache must own a spill").join();
        }
    }

    private boolean fits(long bytes, int replaced, long credit) {
        return values.size() - replaced < maximumEntries && retained - credit <= maximumBytes - bytes;
    }

    private void spill(Eviction<T> eviction) {
        Cached<T> victim = eviction.victim();
        CompletableFuture<Void> result = victim.pendingSpill;
        try { victim.spill.accept(victim.payload); }
        catch (RuntimeException | Error failure) {
            synchronized (this) { victim.pendingSpill = null; }
            result.completeExceptionally(failure);
            throw failure;
        }
        synchronized (this) {
            values.remove(eviction.key()); retained -= victim.bytes;
        }
        result.complete(null);
    }

    // Boxed key, map entry/table share and Cached wrapper, conservatively rounded upward.
    static long entryBytes(long payloadBytes) { return StructureMetadata.retainedSum(256, payloadBytes); }
    synchronized int size() { return values.size(); }
    synchronized long retainedBytes() { return retained; }
}
