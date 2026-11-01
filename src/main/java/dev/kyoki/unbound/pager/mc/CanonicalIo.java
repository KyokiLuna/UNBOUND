package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Consumer;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.scanner.NbtScanner;
import net.minecraft.util.math.ChunkPos;

/** Storage runs on one native IO lane; enqueue coalescing is protected separately at the caller boundary. */
public final class CanonicalIo {
    private record Write(FrameState frame, ChunkPos pos) { }
    private record Enqueue(FrameState frame, ChunkPos pos, String stamp, Object segment) { }
    private static final class Pending {
        NbtCompound nbt;
        final CompletableFuture<Void> done = new CompletableFuture<>();
        Pending(NbtCompound nbt) { this.nbt = nbt; }
    }
    private static final class Revision {
        Object token = new Object();
        final Set<Snapshot> readers = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<CanonicalSavedLight.Lease> lightReaders = Collections.newSetFromMap(new IdentityHashMap<>());
    }
    public static final class Snapshot {
        private final UnboundStorage.WindowRead read;
        private final Map<LogicalChunkKey, Object> revisions;
        private final FrameState frame;
        private final ChunkPos pos;
        private boolean finished;
        Snapshot(UnboundStorage.WindowRead read, Map<LogicalChunkKey, Object> revisions, FrameState frame, ChunkPos pos) {
            this.read = read; this.revisions = revisions; this.frame = frame; this.pos = pos;
        }
        public UnboundStorage.WindowRead read() { return read; }
    }
    /** A stale authoritative read must be inspected again; a valid optional reuse miss may retain its NBT. */
    public record SavedLightRead(boolean stale, CanonicalSavedLight.Lease lease) { }
    private final UnboundStorage storage;
    private final Map<Write, Exception> failedWrites = new LinkedHashMap<>();
    // Only outstanding native tasks retain NBT; a read/barrier prevents coalescing across its observable order.
    private final Map<Enqueue, Pending> pending = new HashMap<>();
    private Object segment = new Object();
    // Only active private preparations retain revisions, rather than every column ever visited.
    private final Map<LogicalChunkKey, Revision> revisions = new HashMap<>();
    public CanonicalIo(UnboundStorage storage) {
        if (!storage.canonicalSections()) throw new IllegalArgumentException("Captured IO requires explicit canonical storage");
        this.storage = storage;
    }
    public FrameState capture() { return storage.captureFrame(); }

    public CompletableFuture<Void> enqueueWrite(FrameState frame, ChunkPos pos, NbtCompound nbt,
            Function<Callable<Void>, CompletableFuture<Void>> nativeRun) {
        Pending entry;
        Enqueue key;
        synchronized (pending) {
            key = new Enqueue(frame, pos, nbt != null && nbt.contains(CanonicalTickMetadata.STORAGE_FRAME)
                    ? nbt.getString(CanonicalTickMetadata.STORAGE_FRAME) : "", segment);
            entry = pending.get(key);
            NbtCompound snapshot = nbt == null ? null : nbt.copy();
            if (entry != null) { entry.nbt = snapshot; return entry.done; }
            entry = new Pending(snapshot); pending.put(key, entry);
        }
        Pending captured = entry;
        try {
            nativeRun.apply(() -> {
                NbtCompound snapshot;
                synchronized (pending) { pending.remove(key); snapshot = captured.nbt; }
                write(frame, pos, snapshot); return null;
            }).whenComplete((unused, failure) -> {
                if (failure == null) captured.done.complete(null); else captured.done.completeExceptionally(failure);
            });
        } catch (RuntimeException failure) {
            synchronized (pending) { pending.remove(key, captured); }
            captured.done.completeExceptionally(failure);
        }
        return captured.done;
    }
    public void fence() { synchronized (pending) { segment = new Object(); } }

    public void write(FrameState captured, ChunkPos pos, NbtCompound snapshot) throws IOException {
        FrameState source = captured;
        Set<CanonicalSavedLight.Lease> lightReaders = Set.of(); boolean completed = false;
        try {
            source = storage.sourceFrame(captured, snapshot);
            lightReaders = beginLightWrite(source, pos);
            storage.writeCaptured(source, pos, snapshot);
            failedWrites.remove(new Write(source, pos));
            completed = true;
        } catch (Exception failure) {
            failedWrites.put(new Write(source, pos), failure);
            Unbound.LOGGER.error("Canonical write remains unsaved at {} in {}", pos, source, failure);
            throw asIo(failure);
        } finally { changed(source, pos); finishLightWrite(source, pos, lightReaders, completed); }
    }
    public NbtCompound read(FrameState captured, ChunkPos pos) throws IOException {
        requireWrites(); return storage.readCaptured(captured, pos);
    }
    public void scan(FrameState captured, ChunkPos pos, NbtScanner scanner) throws IOException {
        requireWrites(); storage.scanCaptured(captured, pos, scanner);
    }
    public UnboundStorage.WindowRead inspect(FrameState captured, ChunkPos pos) throws IOException {
        requireWrites(); return storage.inspect(captured, pos);
    }
    public NbtCompound captureSkyWitnesses(FrameState captured, ChunkPos pos) throws IOException {
        requireWrites(); return storage.captureSkyWitnesses(captured, pos);
    }
    public boolean validateSkyWitnesses(FrameState captured, ChunkPos pos, NbtCompound witnesses) throws IOException {
        requireWrites(); return storage.validateSkyWitnesses(captured, pos, witnesses);
    }
    public Snapshot snapshot(FrameState captured, ChunkPos pos) throws IOException {
        requireWrites();
        var read = storage.inspect(captured, pos);
        var marks = new LinkedHashMap<LogicalChunkKey, Object>();
        // The recipient owns mutable clocks, entities and pending state, so any write there fences it.
        // Neighbors contribute only geometry and SKY authority. Their exact durable witnesses below
        // avoid discarding completed work when overlapping preparations merely save light or clocks.
        marks.put(column(captured, pos), null);
        marks.replaceAll((key, unused) -> revisions.computeIfAbsent(key, ignored -> new Revision()).token);
        Snapshot result = new Snapshot(read, Map.copyOf(marks), captured, pos);
        for (var key : marks.keySet()) revisions.get(key).readers.add(result);
        return result;
    }
    /** Convert this exact ready read into a live lease without a validation/release gap on the native IO lane. */
    public SavedLightRead savedLight(Snapshot snapshot, FrameState frame, ChunkPos pos,
            Consumer<CanonicalSavedLight.Lease> release) throws IOException {
        try {
            requireWrites();
            if (snapshot.finished || !snapshot.frame.equals(frame) || !snapshot.pos.equals(pos)) return new SavedLightRead(true, null);
            for (var mark : snapshot.revisions.entrySet()) if (revisions.get(mark.getKey()).token != mark.getValue()) return new SavedLightRead(true, null);
            if (!snapshot.read.ready() || !snapshot.read.nbt().getBoolean("isLightOn")) return new SavedLightRead(false, null);
            var proof = snapshot.read.nbt().getCompound(CanonicalSkyLight.TAG);
            if (!storage.validateSkyWitnesses(frame, pos, proof.getCompound("witnesses"))) return new SavedLightRead(true, null);
            var sources = new LinkedHashMap<LogicalChunkKey, dev.kyoki.unbound.pager.CanonicalSkyRoofIndex.Revisions>();
            for (int z = pos.z - 1; z <= pos.z + 1; z++) for (int x = pos.x - 1; x <= pos.x + 1; x++) {
                var neighbor = new ChunkPos(x, z);
                sources.put(column(frame, neighbor), storage.columnRevisions(frame, neighbor));
            }
            var lease = new CanonicalSavedLight.Lease(frame, pos, column(frame, pos), sources, release);
            for (var key : sources.keySet()) revisions.computeIfAbsent(key, ignored -> new Revision()).lightReaders.add(lease);
            return new SavedLightRead(false, lease);
        } finally { release(snapshot); }
    }
    public void release(CanonicalSavedLight.Lease lease) {
        for (var key : lease.sources.keySet()) {
            var revision = revisions.get(key);
            if (revision == null) continue;
            revision.lightReaders.remove(lease);
            if (revision.readers.isEmpty() && revision.lightReaders.isEmpty()) revisions.remove(key);
        }
    }
    public boolean publish(Snapshot snapshot, FrameState frame, ChunkPos pos, NbtCompound completed) throws IOException {
        if (snapshot.finished) throw new IllegalStateException("Preparation snapshot has already finished");
        boolean writing = false;
        Set<CanonicalSavedLight.Lease> lightReaders = Set.of(); boolean completedWrite = false;
        try {
            requireWrites();
            for (var mark : snapshot.revisions.entrySet()) if (revisions.get(mark.getKey()).token != mark.getValue()) return false;
            if (!completed.contains(CanonicalSkyLight.TAG, net.minecraft.nbt.NbtElement.COMPOUND_TYPE))
                throw new IOException("A prepared LIGHT result must carry source witnesses");
            if (!storage.validateSkyWitnesses(frame, pos, completed.getCompound(CanonicalSkyLight.TAG).getCompound("witnesses")))
                return false;
            writing = true;
            lightReaders = beginLightWrite(frame, pos);
            storage.publishPrepared(frame, pos, completed);
            changed(frame, pos);
            storage.sync();
            completedWrite = true;
            return true;
        } catch (Exception failure) {
            if (writing) { changed(frame, pos); failedWrites.put(new Write(frame, pos), failure); }
            throw asIo(failure);
        } finally { finishLightWrite(frame, pos, lightReaders, completedWrite); release(snapshot); }
    }
    public void release(Snapshot snapshot) {
        if (snapshot.finished) return;
        snapshot.finished = true;
        for (var key : snapshot.revisions.keySet()) {
            Revision revision = revisions.get(key);
            revision.readers.remove(snapshot);
            if (revision.readers.isEmpty() && revision.lightReaders.isEmpty()) revisions.remove(key);
        }
    }
    private Set<CanonicalSavedLight.Lease> beginLightWrite(FrameState frame, ChunkPos pos) {
        if (pos.x < -PhysicalChunkPosition.LIMIT || pos.x >= PhysicalChunkPosition.LIMIT
                || pos.z < -PhysicalChunkPosition.LIMIT || pos.z >= PhysicalChunkPosition.LIMIT) return Set.of();
        var key = column(frame, pos); var revision = revisions.get(key);
        if (revision == null || revision.lightReaders.isEmpty()) return Set.of();
        var readers = Collections.newSetFromMap(new IdentityHashMap<CanonicalSavedLight.Lease, Boolean>());
        readers.addAll(revision.lightReaders);
        for (var lease : readers) lease.beginWrite(key);
        return readers;
    }
    private void finishLightWrite(FrameState frame, ChunkPos pos, Set<CanonicalSavedLight.Lease> readers, boolean completed) {
        if (readers.isEmpty()) return;
        var key = column(frame, pos);
        dev.kyoki.unbound.pager.CanonicalSkyRoofIndex.Revisions current = null;
        if (completed) try { current = storage.columnRevisions(frame, pos); }
        catch (IOException | RuntimeException uncertain) { /* Optional reuse falls back to native repair. */ }
        for (var lease : readers) lease.endWrite(key, current);
    }
    private void changed(FrameState frame, ChunkPos pos) {
        if (pos.x < -PhysicalChunkPosition.LIMIT || pos.x >= PhysicalChunkPosition.LIMIT
                || pos.z < -PhysicalChunkPosition.LIMIT || pos.z >= PhysicalChunkPosition.LIMIT) return;
        var revision = revisions.get(column(frame, pos));
        if (revision != null) revision.token = new Object();
    }
    private static LogicalChunkKey column(FrameState frame, ChunkPos pos) { return frame.origin().chunkKey(new PhysicalChunkPosition(pos.x, pos.z)); }
    public void complete(boolean sync) throws IOException {
        requireWrites();
        if (sync) try { storage.sync(); }
        catch (java.io.UncheckedIOException failure) { throw failure.getCause(); }
    }
    private void requireWrites() throws IOException {
        if (!failedWrites.isEmpty()) throw new IOException("An earlier canonical write is still unsaved", failedWrites.values().iterator().next());
    }
    private static IOException asIo(Exception failure) { return failure instanceof IOException io ? io : new IOException("Canonical IO failed", failure); }
}
