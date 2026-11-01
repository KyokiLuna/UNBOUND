package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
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
        final Enqueue key;
        final LogicalChunkKey ingressOwner;
        NbtCompound nbt;
        FrameState source;
        LogicalChunkKey owner;
        final CompletableFuture<Void> done = new CompletableFuture<>();
        Pending(Enqueue key, NbtCompound nbt, LogicalChunkKey ingressOwner) { this.key = key; this.nbt = nbt; this.ingressOwner = ingressOwner; }
    }
    private static final class Revision {
        Object token = new Object();
        final Set<Snapshot> readers = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<CanonicalSavedLight.Lease> lightReaders = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<CanonicalBeacon.Lease> beaconReaders = Collections.newSetFromMap(new IdentityHashMap<>());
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
    // Actor-owned admission order. Physical slots from different frames never share an owner by accident.
    private final Set<Pending> admitted = new java.util.LinkedHashSet<>();
    private final Map<LogicalChunkKey, Pending> lastPendingByOwner = new HashMap<>();
    private Pending lastEnqueued;
    private Object segment = new Object();
    private final int dependencyRadius;
    // Only active private preparations retain revisions, rather than every column ever visited.
    private final Map<LogicalChunkKey, Revision> revisions = new HashMap<>();
    public CanonicalIo(UnboundStorage storage) {
        if (!storage.canonicalSections()) throw new IllegalArgumentException("Captured IO requires explicit canonical storage");
        this.storage = storage;
        dependencyRadius = StorageTranslation.Kind.ofDirectory(storage.root().getFileName().toString()) == StorageTranslation.Kind.REGION ? 1 : 0;
    }
    private final Set<CanonicalBeacon.Lease> beaconLeases = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public FrameState capture() { return storage.captureFrame(); }

    public CompletableFuture<Void> enqueueWrite(FrameState frame, ChunkPos pos, NbtCompound nbt,
            Function<Callable<Void>, CompletableFuture<Void>> nativeRun) {
        FrameState ingressFrame = CanonicalIngressStamp.source(frame, nbt);
        LogicalChunkKey ingressOwner = ingressFrame == null ? null : owner(ingressFrame, pos);
        Pending entry;
        Enqueue key;
        synchronized (pending) {
            // Register the captured input and close matching authority atomically with
            // query lease admission. Only an unreceipted external paged stamp is unknown.
            for (var lease : beaconLeases) if (ingressOwner == null || lease.owner.equals(ingressOwner)) lease.invalidate();
            key = new Enqueue(frame, pos, nbt != null && nbt.contains(CanonicalTickMetadata.STORAGE_FRAME, net.minecraft.nbt.NbtElement.STRING_TYPE)
                    ? nbt.getString(CanonicalTickMetadata.STORAGE_FRAME) : null, segment);
            entry = pending.get(key);
            NbtCompound snapshot = nbt == null ? null : nbt.copy();
            // Different capture/stamp keys can resolve to the same exact logical owner.
            // Do not move a newer replacement ahead of an intervening native admission.
            if (entry != null && entry == lastEnqueued) { entry.nbt = snapshot; return entry.done; }
            entry = new Pending(key, snapshot, ingressOwner); pending.put(key, entry);
            lastEnqueued = entry;
        }
        Pending captured = entry;
        try {
            nativeRun.apply(() -> {
                NbtCompound snapshot;
                synchronized (pending) {
                    // Freeze this admitted input. Later caller writes own another foreground admission.
                    pending.remove(key, captured); snapshot = captured.nbt;
                    if (lastEnqueued == captured) lastEnqueued = null;
                }
                try {
                    // A serializer may have captured an older frame before this caller enqueued it.
                    captured.source = storage.sourceFrame(frame, snapshot);
                    captured.owner = owner(captured.source, pos);
                    invalidateBeacons(captured.source, pos);
                    Pending previous = captured.owner == null ? null : lastPendingByOwner.get(captured.owner);
                    if (previous != null && previous.source.equals(captured.source) && previous.key.pos().equals(pos)
                            && java.util.Objects.equals(previous.key.stamp(), key.stamp())) {
                        // Only this owner's latest same-window publication can absorb a newer save.
                        // Unrelated reads need no seal: their dependencies were already materialized.
                        previous.nbt = snapshot;
                        captured.nbt = null;
                        CompletableFuture<Void> follower = captured.done;
                        // Capture only the follower future, never its discarded Pending/NBT payload.
                        previous.done.whenComplete((unused, failure) -> {
                            if (failure == null) follower.complete(null); else follower.completeExceptionally(failure);
                        });
                    } else {
                        admitted.add(captured);
                        if (captured.owner != null) lastPendingByOwner.put(captured.owner, captured);
                    }
                } catch (Exception failure) {
                    failedWrites.put(new Write(frame, pos), failure);
                    changed(frame, pos);
                    synchronized (pending) { pending.remove(key, captured); }
                    captured.done.completeExceptionally(failure);
                    Unbound.LOGGER.error("Canonical write could not resolve its captured owner at {} in {}", pos, frame, failure);
                }
                return null;
            }).whenComplete((unused, failure) -> {
                if (failure != null) {
                    synchronized (pending) { pending.remove(key, captured); }
                    captured.done.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException failure) {
            synchronized (pending) { pending.remove(key, captured); }
            captured.done.completeExceptionally(failure);
        }
        return captured.done;
    }
    public void fence() { synchronized (pending) { segment = new Object(); lastEnqueued = null; } }

    /** Called only by the native BACKGROUND writeResult callback; a foreground reader may already have claimed it. */
    public boolean writeNext() {
        if (!admitted.isEmpty()) publishPending(admitted.iterator().next());
        return !admitted.isEmpty();
    }

    /** The actor observes all earlier foreground admissions; future writes remain outside this flush. */
    public CompletableFuture<Void> pendingCompletion() {
        // A later admission must not replace any payload observed by this flush boundary.
        lastPendingByOwner.clear();
        return CompletableFuture.allOf(admitted.stream().map(write -> write.done).toArray(CompletableFuture[]::new));
    }

    private void publishPending(Pending entry) {
        if (!admitted.remove(entry)) return;
        if (entry.owner != null) lastPendingByOwner.remove(entry.owner, entry);
        NbtCompound snapshot;
        synchronized (pending) {
            pending.remove(entry.key, entry); snapshot = entry.nbt;
            if (lastEnqueued == entry) lastEnqueued = null;
        }
        try {
            write(entry.source, entry.key.pos(), snapshot, true);
            entry.done.complete(null);
        } catch (Exception failure) { entry.done.completeExceptionally(failure); }
    }

    private static LogicalChunkKey owner(FrameState frame, ChunkPos pos) {
        return pos.x < -PhysicalChunkPosition.LIMIT || pos.x >= PhysicalChunkPosition.LIMIT
                || pos.z < -PhysicalChunkPosition.LIMIT || pos.z >= PhysicalChunkPosition.LIMIT ? null : column(frame, pos);
    }

    /** Apply earlier pending edits for exactly the columns this native operation can observe, in their admission order. */
    private void materialize(FrameState frame, ChunkPos pos) {
        if (admitted.isEmpty()) return;
        var dependencies = new HashSet<LogicalChunkKey>();
        for (int z = pos.z - dependencyRadius; z <= pos.z + dependencyRadius; z++)
            for (int x = pos.x - dependencyRadius; x <= pos.x + dependencyRadius; x++) {
                var key = owner(frame, new ChunkPos(x, z));
                if (key != null) dependencies.add(key);
            }
        var observed = new ArrayList<Pending>();
        for (var entry : admitted) if (dependencies.contains(entry.owner)) observed.add(entry);
        // Publish every earlier replacement even if a preceding failed write is retried by a later entry.
        for (var entry : observed) publishPending(entry);
    }

    public void write(FrameState captured, ChunkPos pos, NbtCompound snapshot) throws IOException {
        write(captured, pos, snapshot, false);
    }

    private void write(FrameState captured, ChunkPos pos, NbtCompound snapshot, boolean sourceResolved) throws IOException {
        FrameState source = captured;
        Set<CanonicalSavedLight.Lease> lightReaders = Set.of(); boolean completed = false;
        try {
            if (!sourceResolved) source = storage.sourceFrame(captured, snapshot);
            invalidateBeacons(source, pos);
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
        materialize(captured, pos); requireWrites(); return storage.readCaptured(captured, pos);
    }
    public void scan(FrameState captured, ChunkPos pos, NbtScanner scanner) throws IOException {
        materialize(captured, pos); requireWrites(); storage.scanCaptured(captured, pos, scanner);
    }
    public UnboundStorage.WindowRead inspect(FrameState captured, ChunkPos pos) throws IOException {
        materialize(captured, pos); requireWrites(); return storage.inspect(captured, pos);
    }
    public CanonicalBeacon.Read beaconStep(FrameState frame, ChunkPos pos, int localX, int localZ,
            int topSection, dev.kyoki.unbound.spatial.ExactInteger cursor, CanonicalBeacon.Lease previous,
            Consumer<CanonicalBeacon.Lease> release) throws IOException {
        materialize(frame, pos); requireWrites();
        if (previous != null && !previous.usable(frame, pos))
            return new CanonicalBeacon.Read(new CanonicalBeacon.Page(CanonicalBeacon.Result.UNKNOWN, null), previous);
        var lease = beaconLease(frame, pos, previous, release);
        try { return new CanonicalBeacon.Read(storage.beaconStep(frame, pos, localX, localZ, topSection, cursor), lease); }
        catch (IOException | RuntimeException failure) { lease.invalidate(); lease.close(); throw failure; }
    }
    public CanonicalBeacon.Body beaconBody(FrameState frame, ChunkPos pos, dev.kyoki.unbound.spatial.ExactInteger sectionY,
            CanonicalBeacon.Lease previous, Consumer<CanonicalBeacon.Lease> release) throws IOException {
        materialize(frame, pos); requireWrites();
        var lease = beaconLease(frame, pos, previous, release);
        try { return new CanonicalBeacon.Body(storage.savedBeaconGeometry(frame, pos, sectionY), lease); }
        catch (IOException | RuntimeException failure) { lease.invalidate(); lease.close(); throw failure; }
    }
    private CanonicalBeacon.Lease beaconLease(FrameState frame, ChunkPos pos, CanonicalBeacon.Lease previous,
            Consumer<CanonicalBeacon.Lease> release) {
        var lease = previous;
        synchronized (pending) {
            if (lease == null) {
                lease = new CanonicalBeacon.Lease(frame, pos, column(frame, pos), release);
                revisions.computeIfAbsent(lease.owner, ignored -> new Revision()).beaconReaders.add(lease);
                beaconLeases.add(lease);
            }
            for (var input : pending.values()) if (input.ingressOwner == null || input.ingressOwner.equals(lease.owner)) lease.invalidate();
        }
        return lease;
    }
    public void release(CanonicalBeacon.Lease lease) {
        beaconLeases.remove(lease);
        var revision = revisions.get(lease.owner);
        if (revision == null) return;
        revision.beaconReaders.remove(lease);
        if (revision.readers.isEmpty() && revision.lightReaders.isEmpty() && revision.beaconReaders.isEmpty()) revisions.remove(lease.owner);
    }
    private void invalidateBeacons(FrameState frame, ChunkPos pos) {
        var key = owner(frame, pos);
        var revision = key == null ? null : revisions.get(key);
        if (revision != null) for (var lease : revision.beaconReaders) lease.invalidate();
    }

    public NbtCompound captureSkyWitnesses(FrameState captured, ChunkPos pos) throws IOException {
        materialize(captured, pos); requireWrites(); return storage.captureSkyWitnesses(captured, pos);
    }
    public boolean validateSkyWitnesses(FrameState captured, ChunkPos pos, NbtCompound witnesses) throws IOException {
        materialize(captured, pos); requireWrites(); return storage.validateSkyWitnesses(captured, pos, witnesses);
    }
    public Snapshot snapshot(FrameState captured, ChunkPos pos) throws IOException {
        materialize(captured, pos); requireWrites();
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
            materialize(frame, pos);
            requireWrites();
            if (snapshot.finished || !snapshot.frame.equals(frame) || !snapshot.pos.equals(pos)) return new SavedLightRead(true, null);
            for (var mark : snapshot.revisions.entrySet()) if (revisions.get(mark.getKey()).token != mark.getValue()) return new SavedLightRead(true, null);
            if (!snapshot.read.ready() || !snapshot.read.nbt().getBoolean("isLightOn")) return new SavedLightRead(false, null);
            var proof = snapshot.read.nbt().getCompound(CanonicalSkyLight.TAG);
            var checked = storage.validatedSkyWitnesses(frame, pos, proof.getCompound("witnesses"));
            if (checked.isEmpty()) return new SavedLightRead(true, null);
            var sources = checked.orElseThrow();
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
            if (revision.readers.isEmpty() && revision.lightReaders.isEmpty() && revision.beaconReaders.isEmpty()) revisions.remove(key);
        }
    }
    public boolean publish(Snapshot snapshot, FrameState frame, ChunkPos pos, NbtCompound completed) throws IOException {
        if (snapshot.finished) throw new IllegalStateException("Preparation snapshot has already finished");
        boolean writing = false;
        Set<CanonicalSavedLight.Lease> lightReaders = Set.of(); boolean completedWrite = false;
        try {
            materialize(frame, pos);
            requireWrites();
            for (var mark : snapshot.revisions.entrySet()) if (revisions.get(mark.getKey()).token != mark.getValue()) return false;
            if (!completed.contains(CanonicalSkyLight.TAG, net.minecraft.nbt.NbtElement.COMPOUND_TYPE))
                throw new IOException("A prepared LIGHT result must carry source witnesses");
            if (!storage.validateSkyWitnesses(frame, pos, completed.getCompound(CanonicalSkyLight.TAG).getCompound("witnesses")))
                return false;
            writing = true;
            invalidateBeacons(frame, pos);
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
            if (revision.readers.isEmpty() && revision.lightReaders.isEmpty() && revision.beaconReaders.isEmpty()) revisions.remove(key);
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
