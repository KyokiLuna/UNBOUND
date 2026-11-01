package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.SharedConstants;
import net.minecraft.Bootstrap;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.scanner.NbtCollector;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.StorageIoWorker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalIoWorkerTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;
    @BeforeAll static void version() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }

    @Test void realDelayedWorkerCapturesReadScanWritesAndNullAcrossTwoFramesAtTheSamePhysicalSlots() throws Exception {
        Path dimension = fresh("captured");
        var before = FrameState.zero(SPACE);
        var after = before.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO).movedPages(1);
        var live = FrameRegistry.forDimension(dimension, SPACE);
        var pos = new ChunkPos(2, -3); var deleted = new ChunkPos(3, -3);
        var release = new CountDownLatch(1);
        try (var worker = new Worker(dimension.resolve("entities"))) {
            worker.setResult(deleted, entity("minecraft:sheep", deleted, 32)).get(10, TimeUnit.SECONDS);
            var stopped = stopLane(worker, release);
            var old = entity("minecraft:cow", pos, 32);
            var oldWrite = worker.setResult(pos, old);
            var oldRead = worker.readChunkData(pos);
            // A later same-frame write cannot change the value observed by the earlier read.
            var nextOldWrite = worker.setResult(pos, entity("minecraft:chicken", pos, 48));
            var nullWrite = worker.setResult(deleted, null);
            live.commit(after);
            var newWrite = worker.setResult(pos, entity("minecraft:pig", pos, 64));
            var newNullSlot = worker.setResult(deleted, entity("minecraft:rabbit", deleted, 80));
            var newRead = worker.readChunkData(pos);
            var newDeletedRead = worker.readChunkData(deleted);
            live.commit(before);
            var finalOldRead = worker.readChunkData(pos);
            var nullRead = worker.readChunkData(deleted);
            var scanned = new NbtCollector(); var scan = worker.scanChunk(pos, scanned);
            old.getList("Entities", NbtElement.COMPOUND_TYPE).getCompound(0).putString("id", "minecraft:changed_after_enqueue");
            var barrier = worker.completeAll(true);
            release.countDown();
            CompletableFuture.allOf(stopped, oldWrite, nextOldWrite, nullWrite, newWrite, newNullSlot, scan, barrier).get(30, TimeUnit.SECONDS);
            assertEquals("minecraft:cow", id(oldRead.get(10, TimeUnit.SECONDS)));
            assertEquals("minecraft:chicken", id(finalOldRead.get(10, TimeUnit.SECONDS)));
            assertEquals("minecraft:pig", id(newRead.get(10, TimeUnit.SECONDS)));
            assertEquals("minecraft:rabbit", id(newDeletedRead.get(10, TimeUnit.SECONDS)));
            assertTrue(nullRead.get(10, TimeUnit.SECONDS).orElseThrow().getList("Entities", NbtElement.COMPOUND_TYPE).isEmpty());
            assertEquals("minecraft:chicken", ((NbtCompound)scanned.getRoot()).getList("Entities", NbtElement.COMPOUND_TYPE).getCompound(0).getString("id"));
        } finally { release.countDown(); }
        try (var worker = new Worker(dimension.resolve("entities"))) {
            assertEquals("minecraft:chicken", id(worker.readChunkData(pos).get(10, TimeUnit.SECONDS)));
            assertTrue(worker.readChunkData(deleted).get(10, TimeUnit.SECONDS).orElseThrow().getList("Entities", NbtElement.COMPOUND_TYPE).isEmpty());
            live.commit(after);
            assertEquals("minecraft:pig", id(worker.readChunkData(pos).get(10, TimeUnit.SECONDS)));
            assertEquals("minecraft:rabbit", id(worker.readChunkData(deleted).get(10, TimeUnit.SECONDS)));
        }
    }

    @Test void failedQueuedWriteIsVisibleToItsFutureAndFlushUntilExactRetrySucceeds() throws Exception {
        Path dimension = fresh("failure"); var pos = new ChunkPos(2, -3);
        try (var worker = new Worker(dimension.resolve("entities"))) {
            var failed = worker.setResult(pos, entity("minecraft:cow", pos, 10000));
            assertThrows(java.util.concurrent.ExecutionException.class, () -> failed.get(10, TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.ExecutionException.class, () -> worker.completeAll(false).get(10, TimeUnit.SECONDS));
            worker.setResult(pos, entity("minecraft:cow", pos, 32)).get(10, TimeUnit.SECONDS);
            worker.completeAll(true).get(10, TimeUnit.SECONDS);
            assertEquals("minecraft:cow", id(worker.readChunkData(pos).get(10, TimeUnit.SECONDS)));
        }
    }

    @Test void stalePrivatePreparationCannotReplaceNewerBodyEditsAndUnrelatedColumnsDoNotBlockPublication() throws Exception {
        Path dimension = fresh("publication"); var pos = new ChunkPos(2, -3); var frame = FrameState.zero(SPACE);
        var older = CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 100);
        var edited = CanonicalWindowStorageTest.terrain(pos, "minecraft:diamond_block", 100);
        try (var worker = new Worker(dimension.resolve("region"))) {
            var io = (CanonicalIoAccess)(Object)worker;
            worker.setResult(pos, older).get(10, TimeUnit.SECONDS);
            var first = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            worker.setResult(pos, edited).get(10, TimeUnit.SECONDS);
            assertFalse(io.unbound$publishCaptured(first, frame, pos, older).get(10, TimeUnit.SECONDS), "private work must retry after a saved body changed");
            var unresolved = io.unbound$inspectCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            assertEquals("minecraft:diamond_block", firstBlock(unresolved.nbt()));
            assertTrue(unresolved.needsLighting(), "geometry is preserved while its unknown light remains unadmitted");
            var second = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            var unrelated = new ChunkPos(100, 100);
            worker.setResult(unrelated, CanonicalWindowStorageTest.terrain(unrelated, "minecraft:gold_block", 100)).get(10, TimeUnit.SECONDS);
            CanonicalWindowStorageTest.completeLayoutAuthority(((RegionStorageAccess)(Object)worker.storage).unbound$storage(), frame, pos, second.read().nbt());
            assertTrue(io.unbound$publishCaptured(second, frame, pos, second.read().nbt()).get(10, TimeUnit.SECONDS), "an unrelated logical column does not invalidate prepared incoming work");
            assertEquals("minecraft:diamond_block", firstBlock(worker.readChunkData(pos).get(10, TimeUnit.SECONDS).orElseThrow()));
            worker.completeAll(true).get(10, TimeUnit.SECONDS);
        }
    }

    @Test void neighborMetadataWritesDoNotDiscardCompletedLightingButGeometryChangesRetry() throws Exception {
        Path dimension = fresh("neighbor-publication"); var pos = new ChunkPos(2, -3); var neighbor = new ChunkPos(3, -3);
        var frame = FrameState.zero(SPACE);
        try (var worker = new Worker(dimension.resolve("region"))) {
            var io = (CanonicalIoAccess)(Object)worker;
            var storage = ((RegionStorageAccess)(Object)worker.storage).unbound$storage();
            worker.setResult(pos, CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 100)).get(10, TimeUnit.SECONDS);
            var adjacent = CanonicalWindowStorageTest.terrain(neighbor, "minecraft:stone", 100);
            worker.setResult(neighbor, adjacent).get(10, TimeUnit.SECONDS);
            var first = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            CanonicalWindowStorageTest.completeLayoutAuthority(storage, frame, pos, first.read().nbt());
            adjacent.putLong("InhabitedTime", 987);
            worker.setResult(neighbor, adjacent).get(10, TimeUnit.SECONDS);
            assertTrue(io.unbound$publishCaptured(first, frame, pos, first.read().nbt()).get(10, TimeUnit.SECONDS),
                    "neighbor clocks/light metadata do not change the geometry used by completed LIGHT");
            var second = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            CanonicalWindowStorageTest.completeLayoutAuthority(storage, frame, pos, second.read().nbt());
            worker.setResult(neighbor, CanonicalWindowStorageTest.terrain(neighbor, "minecraft:glowstone", 100)).get(10, TimeUnit.SECONDS);
            assertFalse(io.unbound$publishCaptured(second, frame, pos, second.read().nbt()).get(10, TimeUnit.SECONDS),
                    "changed neighbor geometry must retry rather than publish stale light or poison IO");
            worker.completeAll(true).get(10, TimeUnit.SECONDS);
        }
    }

    @Test void delayedSavedLightLeasePreservesNeighborMetadataButRejectsGeometryTargetWritesAndWrongFrames() throws Exception {
        Path dimension = fresh("saved-light-lease"); var frame = FrameState.zero(SPACE);
        var pos = new ChunkPos(2, -3); var neighbor = new ChunkPos(3, -3);
        var release = new CountDownLatch(1);
        try (var worker = new Worker(dimension.resolve("region"))) {
            var io = (CanonicalIoAccess)(Object)worker;
            var storage = ((RegionStorageAccess)(Object)worker.storage).unbound$storage();
            var adjacent = CanonicalWindowStorageTest.terrain(neighbor, "minecraft:stone", 100);
            worker.setResult(pos, CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 100)).get(10, TimeUnit.SECONDS);
            worker.setResult(neighbor, adjacent).get(10, TimeUnit.SECONDS);
            assertNull(lease(io, io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS), frame, pos),
                    "a saved FULL flag without completed light authority cannot create a reuse lease");
            var ready = completedSnapshot(io, storage, frame, pos);
            assertTrue(ready.read().ready());
            var lease = lease(io, ready, frame, pos);
            assertNotNull(lease); assertTrue(lease.usable(frame, pos));
            assertFalse(lease.usable(frame.movedPages(1), pos));
            adjacent.putLong("LastUpdate", 200);
            worker.setResult(neighbor, adjacent).get(10, TimeUnit.SECONDS);
            assertTrue(lease.usable(frame, pos), "a neighboring metadata-only publication preserves the leased solve");
            var stopped = stopLane(worker, release);
            var changed = worker.setResult(neighbor, CanonicalWindowStorageTest.terrain(neighbor, "minecraft:glowstone", 200));
            assertTrue(lease.usable(frame, pos), "the queued IO write has not changed durable geometry yet; live identity fencing is separate");
            release.countDown(); CompletableFuture.allOf(stopped, changed).get(20, TimeUnit.SECONDS);
            assertFalse(lease.usable(frame, pos), "an actual delayed geometry publication invalidates the lease before PRE can reuse it");
            lease.close();
            var target = lease(io, completedSnapshot(io, storage, frame, pos), frame, pos);
            assertNotNull(target); assertTrue(target.usable(frame, pos));
            var metadata = storage.inspect(frame, pos).nbt(); metadata.putLong("InhabitedTime", 88);
            worker.setResult(pos, metadata).get(10, TimeUnit.SECONDS);
            assertFalse(target.usable(frame, pos), "any recipient write fences its saved native arrays and mutable state");
            target.close();
            var failed = lease(io, completedSnapshot(io, storage, frame, pos), frame, pos);
            assertNotNull(failed);
            var invalid = CanonicalWindowStorageTest.terrain(neighbor, "minecraft:stone", 300); invalid.putInt("yPos", 10000);
            assertThrows(java.util.concurrent.ExecutionException.class, () -> worker.setResult(neighbor, invalid).get(10, TimeUnit.SECONDS));
            assertFalse(failed.usable(frame, pos), "an interrupted/failed semantic write cannot release a busy lease back into reuse");
            failed.close(); worker.setResult(neighbor, adjacent).get(10, TimeUnit.SECONDS);
            var wrongFrame = completedSnapshot(io, storage, frame, pos);
            assertTrue(io.unbound$leaseSavedLight(wrongFrame, frame.movedPages(1), pos).get(10, TimeUnit.SECONDS).stale());
            worker.completeAll(true).get(10, TimeUnit.SECONDS);
            var ownerField = StorageIoWorker.class.getDeclaredField("unbound$captured"); ownerField.setAccessible(true);
            var readersField = CanonicalIo.class.getDeclaredField("revisions"); readersField.setAccessible(true);
            assertTrue(((java.util.Map<?, ?>)readersField.get(ownerField.get(worker))).isEmpty(), "completed, rejected and explicitly closed reads retain no IO reader membership");
        } finally { release.countDown(); }
    }

    @Test void aWriteBetweenReadyInspectionAndLeaseRefreshesAdmissionInsteadOfReturningOldBlocksTicksOrRoofProof() throws Exception {
        Path dimension = fresh("saved-light-read-race"); var frame = FrameState.zero(SPACE);
        var pos = new ChunkPos(2, -3); var neighbor = new ChunkPos(3, -3); var release = new CountDownLatch(1);
        try (var worker = new Worker(dimension.resolve("region"))) {
            var io = (CanonicalIoAccess)(Object)worker;
            var storage = ((RegionStorageAccess)(Object)worker.storage).unbound$storage();
            worker.setResult(pos, CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 100)).get(10, TimeUnit.SECONDS);
            var oldLeaseRead = completedSnapshot(io, storage, frame, pos);
            var oldAdmissionRead = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            var newer = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            var latest = CanonicalWindowStorageTest.terrain(pos, "minecraft:diamond_block", 333);
            latest.putLong(dev.kyoki.unbound.simulation.SimulationCatchUp.TIME_TAG, 333);
            latest.putInt(dev.kyoki.unbound.simulation.SimulationCatchUp.SPEED_TAG, 3);
            var tick = new NbtCompound(); tick.putString("i", "minecraft:diamond_block");
            tick.putInt("x", pos.getStartX() + 3); tick.putInt("y", 32); tick.putInt("z", pos.getStartZ() + 4);
            tick.putInt("t", 7); tick.putInt("p", 0); tick.putLong(CanonicalTickMetadata.DEADLINE, 999); tick.putLong(CanonicalTickMetadata.ORDER, 4);
            latest.getList("block_ticks", NbtElement.COMPOUND_TYPE).add(tick);
            CanonicalWindowStorageTest.completeLayoutAuthority(storage, frame, pos, latest);
            var stopped = stopLane(worker, release);
            var written = io.unbound$publishCaptured(newer, frame, pos, latest);
            var rejected = io.unbound$leaseSavedLight(oldLeaseRead, frame, pos);
            release.countDown(); stopped.get(10, TimeUnit.SECONDS); assertTrue(written.get(20, TimeUnit.SECONDS));
            assertTrue(rejected.get(10, TimeUnit.SECONDS).stale(), "a changed recipient is a stale read, not an optional light-reuse miss");
            var admitted = CanonicalChunkAdmission.load(null, storage, frame, pos, io,
                    CompletableFuture.completedFuture(oldAdmissionRead)).get(20, TimeUnit.SECONDS).orElseThrow();
            assertEquals("minecraft:diamond_block", firstBlock(admitted.nbt()));
            assertEquals(tick, admitted.nbt().getList("block_ticks", NbtElement.COMPOUND_TYPE).getCompound(0));
            assertEquals(333, admitted.nbt().getList(dev.kyoki.unbound.simulation.CanonicalPageSimulation.PAGES_TAG, NbtElement.COMPOUND_TYPE).getCompound(0).getLong("time"));
            assertNotNull(admitted.savedLight()); admitted.savedLight().close();
            var oldInputs = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            assertTrue(oldInputs.read().ready());
            worker.setResult(neighbor, CanonicalWindowStorageTest.terrain(neighbor, "minecraft:glowstone", 444)).get(10, TimeUnit.SECONDS);
            assertTrue(io.unbound$leaseSavedLight(oldInputs, frame, pos).get(10, TimeUnit.SECONDS).stale(),
                    "changed source witnesses require fresh inspection/preparation of excluded floors and guards");
            var refreshed = io.unbound$inspectCaptured(frame, pos).get(10, TimeUnit.SECONDS);
            assertTrue(refreshed.needsLighting()); assertFalse(refreshed.ready());
            assertEquals("minecraft:diamond_block", firstBlock(refreshed.nbt()));
            worker.completeAll(true).get(10, TimeUnit.SECONDS);
        } finally { release.countDown(); }
    }

    private static CanonicalIo.Snapshot completedSnapshot(CanonicalIoAccess io, UnboundStorage storage, FrameState frame, ChunkPos pos) throws Exception {
        var snapshot = io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
        CanonicalWindowStorageTest.completeLayoutAuthority(storage, frame, pos, snapshot.read().nbt());
        assertTrue(io.unbound$publishCaptured(snapshot, frame, pos, snapshot.read().nbt()).get(10, TimeUnit.SECONDS));
        return io.unbound$snapshotCaptured(frame, pos).get(10, TimeUnit.SECONDS);
    }
    private static CanonicalSavedLight.Lease lease(CanonicalIoAccess io, CanonicalIo.Snapshot snapshot, FrameState frame, ChunkPos pos) throws Exception {
        var read = io.unbound$leaseSavedLight(snapshot, frame, pos).get(10, TimeUnit.SECONDS);
        assertFalse(read.stale()); return read.lease();
    }

    private Path fresh(String name) throws Exception {
        Path dimension = directory.resolve(name + "/dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512); return dimension;
    }
    private static final class Worker extends StorageIoWorker {
        Worker(Path path) { super(path, false, "captured-regression"); }
    }
    @SuppressWarnings("unchecked")
    private static CompletableFuture<Void> stopLane(StorageIoWorker worker, CountDownLatch release) throws Exception {
        var entered = new CountDownLatch(1);
        Method run = StorageIoWorker.class.getDeclaredMethod("run", Supplier.class); run.setAccessible(true);
        var result = (CompletableFuture<Void>)run.invoke(worker, (Supplier<Either<Void, Exception>>)() -> {
            entered.countDown();
            try {
                if (!release.await(30, TimeUnit.SECONDS)) return Either.right(new IllegalStateException("fixture did not release native IO lane"));
                return Either.left(null);
            } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return Either.right(interrupted); }
        });
        assertTrue(entered.await(10, TimeUnit.SECONDS), "actual native foreground task owns the delayed worker");
        return result;
    }
    private static NbtCompound entity(String id, ChunkPos at, int y) {
        var root = new NbtCompound(); var list = new NbtList(); var entity = new NbtCompound(); var pos = new NbtList();
        entity.putString("id", id); pos.add(NbtDouble.of(at.getStartX() + 3)); pos.add(NbtDouble.of(y)); pos.add(NbtDouble.of(at.getStartZ() + 4));
        entity.put("Pos", pos); list.add(entity); root.put("Entities", list); return root;
    }
    private static String id(Optional<NbtCompound> root) { return root.orElseThrow().getList("Entities", NbtElement.COMPOUND_TYPE).getCompound(0).getString("id"); }
    private static String firstBlock(NbtCompound root) {
        for (NbtElement element : root.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)element;
            if (section.contains("block_states")) return section.getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name");
        }
        throw new AssertionError("no native body geometry");
    }
}
