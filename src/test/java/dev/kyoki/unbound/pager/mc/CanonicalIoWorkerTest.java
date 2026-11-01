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
