package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Residency manager for chunks keyed by exact logical identity.
 *
 * <pre>
 *            activate                   deactivate (modified)            budget eviction
 *  COLD/WARM/ABSENT ---&gt; HOT ----------------------------&gt; WARM ---------------------------&gt; COLD
 *                            deactivate (pristine): nothing is stored; a stored copy is deleted
 * </pre>
 *
 * <p><b>Payloads are opaque bytes</b> (the integration passes vanilla's already-compressed chunk NBT), so the
 * warm tier is a byte-budgeted LRU, not a second compression layer.
 *
 * <p><b>Pristine elision (D3):</b> a chunk the caller declares pristine (identical to what the generator
 * would produce) is never written. If an older edited copy is stored it is deleted, because the chunk has
 * reverted to generated state.
 *
 * <p><b>Worldgen-version policy:</b> every stored chunk carries the version it was written under. A stored
 * chunk whose version differs from the pager's is <em>never</em> discarded, regenerated or re-stamped by the
 * pager (player edits outrank generator changes); {@link Activation#versionMismatch()} tells the caller so it
 * can decide how to blend it. Chunks written back are stamped with the current version.
 *
 * <p><b>Safety:</b> an entry leaves the warm tier only after its data is durable in the cold tier. If the
 * cold write fails the entry stays dirty in RAM and the exception propagates.
 */
public final class Pager implements Closeable {
    /** Result of {@link #activate}. {@code payload} is empty if nothing is stored (the engine must generate). */
    public record Activation(Optional<byte[]> payload, boolean versionMismatch, Residency from) { }

    private static final class Warm {
        final byte[] payload; // null means "pending delete"
        final int version;
        final boolean dirty;
        Warm(byte[] payload, int version, boolean dirty) { this.payload = payload; this.version = version; this.dirty = dirty; }
        /** Every entry costs at least one byte, so a zero budget is genuinely write-through (even for empty chunks and delete markers). */
        long bytes() { return payload == null ? 1 : Math.max(1, payload.length); }
    }

    private final ColdBacking cold;
    private final PagerConfig config;
    private final Set<LogicalChunkKey> hot = new HashSet<>();
    private final LinkedHashMap<LogicalChunkKey, Warm> warm = new LinkedHashMap<>(16, 0.75f, true);
    private long warmBytes;
    // Eviction or replacement can leave a harmless extra scan until the next flush.
    private boolean mayHaveDirtyEntries;
    private boolean closed;

    public Pager(ColdBacking cold, PagerConfig config) {
        this.cold = cold;
        this.config = config;
    }

    public synchronized Activation activate(LogicalChunkKey key) {
        requireOpen();
        if (hot.contains(key)) throw new IllegalStateException("Chunk is already HOT: " + key);
        try {
            Residency from;
            Optional<StoredChunk> stored;
            var w = warm.get(key);
            if (w != null) {
                persist(key, w);          // data is durable before the engine takes ownership
                removeWarm(key);
                from = Residency.WARM;
                stored = w.payload == null ? Optional.empty() : Optional.of(new StoredChunk(w.payload, w.version));
            } else {
                stored = cold.read(key);
                from = stored.isPresent() ? Residency.COLD : Residency.ABSENT;
            }
            hot.add(key);
            return new Activation(stored.map(StoredChunk::payload), stored.isPresent() && stored.get().worldgenVersion() != config.worldgenVersion(), from);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized void deactivate(LogicalChunkKey key, byte[] payload, boolean pristine) {
        requireOpen();
        if (!hot.contains(key)) throw new IllegalStateException("Chunk is not HOT: " + key);
        try {
            if (pristine) {
                if (cold.contains(key)) putWarm(key, new Warm(null, 0, true)); // revert to generated: drop the stored copy
            } else {
                putWarm(key, new Warm(payload.clone(), config.worldgenVersion(), true));
            }
            hot.remove(key); // ownership moves to the warm tier first: a failed eviction below leaves a consistent, dirty entry
            evictToBudget();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- byte-store API (what the Minecraft integration uses; see pager.mc) ----
    //
    // The engine's chunk IO workers read, rewrite and re-read the same chunk while it stays loaded, so they cannot
    // use the strict activate/deactivate ownership protocol above (that is for a loader that tracks residency,
    // Phase 3). These three calls are the plain key -> bytes view over the same warm and cold tiers.

    /** Read-through lookup (warm, then cold). Does not change ownership. */
    public synchronized Optional<StoredChunk> peek(LogicalChunkKey key) {
        requireOpen();
        try {
            var w = warm.get(key);
            if (w != null) return w.payload == null ? Optional.empty() : Optional.of(new StoredChunk(w.payload, w.version));
            var stored = cold.read(key);
            stored.ifPresent(c -> putWarm(key, new Warm(c.payload(), c.worldgenVersion(), false))); // read cache; clean, evictable
            evictToBudget();
            return stored;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Write-through: durable in the cold tier before this returns (per the store's durability), and cached warm (clean). */
    public synchronized void store(LogicalChunkKey key, byte[] payload) {
        store(key, payload, false);
    }

    /** Callers publish references only after flush has made this record durable. */
    synchronized void storeUnpublished(LogicalChunkKey key, byte[] payload) {
        store(key, payload, true);
    }

    private void store(LogicalChunkKey key, byte[] payload, boolean unpublished) {
        requireOpen();
        try {
            if (unpublished) cold.writeUnpublished(key, payload, config.worldgenVersion());
            else cold.write(key, payload, config.worldgenVersion());
            putWarm(key, new Warm(payload.clone(), config.worldgenVersion(), false));
            evictToBudget();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Removes the stored chunk (no-op if none). */
    public synchronized void erase(LogicalChunkKey key) {
        requireOpen();
        try {
            cold.delete(key);
            removeWarm(key);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized Residency residency(LogicalChunkKey key) {
        requireOpen();
        if (hot.contains(key)) return Residency.HOT;
        var w = warm.get(key);
        if (w != null) return w.payload == null ? Residency.ABSENT : Residency.WARM;
        try {
            return cold.contains(key) ? Residency.COLD : Residency.ABSENT;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes every dirty warm entry to the cold tier and makes it durable. Entries stay cached (clean). */
    public synchronized void flush() {
        requireOpen();
        try {
            if (mayHaveDirtyEntries) {
                var entries = warm.entrySet().iterator();
                while (entries.hasNext()) {
                    var entry = entries.next();
                    var w = entry.getValue();
                    if (!w.dirty) continue;
                    persist(entry.getKey(), w); // On failure keep this entry dirty and retry the scan.
                    if (w.payload == null) {
                        entries.remove();
                        warmBytes -= w.bytes();
                    } else {
                        // Updating in place preserves access order and does not invalidate the iterator.
                        entry.setValue(new Warm(w.payload, w.version, false));
                    }
                }
                mayHaveDirtyEntries = false;
            }
            // Even a clean cache can have unpublished records awaiting a durability barrier.
            cold.sync();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized long warmBytes() { return warmBytes; }
    public synchronized int warmCount() { return warm.size(); }
    public synchronized int hotCount() { return hot.size(); }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        try { flush(); } finally { closed = true; cold.close(); }
    }

    // ---- internals ----

    private void putWarm(LogicalChunkKey key, Warm w) {
        if (w.dirty) mayHaveDirtyEntries = true;
        var old = warm.put(key, w);
        if (old != null) warmBytes -= old.bytes();
        warmBytes += w.bytes();
    }

    private void removeWarm(LogicalChunkKey key) {
        var old = warm.remove(key);
        if (old != null) warmBytes -= old.bytes();
    }

    /** Oldest-first; an entry is removed only after persist() succeeded. */
    private void evictToBudget() throws IOException {
        Iterator<Map.Entry<LogicalChunkKey, Warm>> it = warm.entrySet().iterator();
        while (warmBytes > config.warmBudgetBytes() && it.hasNext()) {
            var e = it.next();
            persist(e.getKey(), e.getValue());   // may throw: entry stays, still dirty
            warmBytes -= e.getValue().bytes();
            it.remove();
        }
    }

    private void persist(LogicalChunkKey key, Warm w) throws IOException {
        if (!w.dirty) return;
        if (w.payload == null) cold.delete(key); else cold.write(key, w.payload, w.version);
    }

    private void requireOpen() { if (closed) throw new IllegalStateException("Pager is closed"); }
}
