package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.nio.file.Path;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalBeaconTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;
    @BeforeAll static void bootstrap() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }

    @Test void savedRemoteStoneClosesTheRayAndDeletionReopensWithoutWalkingTheDistance() throws Exception {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var frame = FrameState.zero(SPACE); var pos = new ChunkPos(-2, 3);
        var remote = new FrameState(frame.origin(), huge, 0);
        Path dimension = directory.resolve("dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512);
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            assertEquals(CanonicalBeacon.Result.OPEN, store.beaconStep(frame, pos, 7, 9, 16, null).result());
            store.writeCaptured(remote, pos, CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 0));
            var blocked = store.beaconStep(frame, pos, 7, 9, 16, null);
            assertEquals(CanonicalBeacon.Result.BLOCKED, blocked.result());
            assertNotNull(blocked.next());
            store.writeCaptured(remote, pos, CanonicalWindowStorageTest.terrain(pos, "minecraft:air", 0));
            assertEquals(CanonicalBeacon.Result.OPEN, store.beaconStep(frame, pos, 7, 9, 16, null).result());
            store.sync();
        }
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            assertEquals(CanonicalBeacon.Result.OPEN, store.beaconStep(frame, pos, 7, 9, 16, null).result());
        }
    }

    @Test void nativeBedrockAndStainablePassButLeavesMustNotBeMistakenForOpaqueRoof() throws Exception {
        var frame = FrameState.zero(SPACE); var remote = frame.movedPages(8); var pos = new ChunkPos(2, -3);
        Path dimension = directory.resolve("dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512);
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            for (String material : new String[]{"minecraft:bedrock", "minecraft:red_stained_glass", "minecraft:oak_leaves"}) {
                store.writeCaptured(remote, pos, CanonicalWindowStorageTest.terrain(pos, material, 0));
                ExactInteger next = null; CanonicalBeacon.Page page;
                do { page = store.beaconStep(frame, pos, 8, 8, 16, next); next = page.next(); }
                while (page.result() == CanonicalBeacon.Result.PENDING);
                assertEquals(CanonicalBeacon.Result.OPEN, page.result(), material);
            }
        }
    }

    @Test void unrelatedIngressPreservesOpenAndReceiptedOldSymbolicOwnerClosesOnlyItsActualColumn() throws Exception {
        var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3); var otherPos = new ChunkPos(50, 50);
        Path dimension = directory.resolve("dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512);
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            var io = new CanonicalIo(store);
            var here = io.beaconStep(frame, pos, 8, 8, 16, null, null, io::release).lease();
            var unrelated = io.beaconStep(frame, otherPos, 8, 8, 16, null, null, io::release).lease();
            var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
            var old = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge, 7);
            var far = io.beaconStep(old, pos, 8, 8, 16, null, null, io::release).lease();
            var tasks = new java.util.ArrayList<java.util.concurrent.Callable<Void>>();
            java.util.function.Function<java.util.concurrent.Callable<Void>, java.util.concurrent.CompletableFuture<Void>> queue = task -> {
                tasks.add(task); return java.util.concurrent.CompletableFuture.completedFuture(null);
            };
            io.enqueueWrite(frame, new ChunkPos(100, 100), CanonicalWindowStorageTest.terrain(new ChunkPos(100, 100), "minecraft:air", 0), queue);
            assertTrue(here.usable(frame, pos)); assertTrue(unrelated.usable(frame, otherPos)); assertTrue(far.usable(old, pos));
            var currentBody = CanonicalWindowStorageTest.terrain(otherPos, "minecraft:air", 0);
            currentBody.putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson(dimension));
            io.enqueueWrite(frame, otherPos, CanonicalIngressStamp.capture(currentBody, frame).copy(), queue);
            assertTrue(here.usable(frame, pos)); assertFalse(unrelated.usable(frame, otherPos)); assertTrue(far.usable(old, pos));
            var oldBody = CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 0);
            oldBody.putString(CanonicalTickMetadata.STORAGE_FRAME, old.toJson(dimension));
            var receipted = CanonicalIngressStamp.capture(oldBody, old).copy();
            assertEquals(old, CanonicalIngressStamp.source(frame, receipted), "symbolic receipt resolves without opening coordinate pages");
            io.enqueueWrite(frame, pos, receipted, queue);
            assertTrue(here.usable(frame, pos), "same physical slot in the new horizontal frame is unrelated");
            assertFalse(far.usable(old, pos), "only the actual old symbolic owner loses authority at ingress");
            receipted.putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson());
            assertEquals(frame, CanonicalIngressStamp.source(old, receipted), "mutated stamp cannot reuse stale receipt authority");
            for (var task : tasks) task.call(); while (io.writeNext()) { }
            here.close(); unrelated.close(); far.close();
        }
    }

    @Test void roofIndexEntryWithoutAuthoritativeFullBodyIsUnknownRatherThanOpen() throws Exception {
        var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3);
        Path dimension = directory.resolve("dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512);
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            var sectionsField = UnboundStorage.class.getDeclaredField("sections"); sectionsField.setAccessible(true);
            var backend = sectionsField.get(store);
            var columnsField = CanonicalWindowStorage.class.getDeclaredField("columns"); columnsField.setAccessible(true);
            var index = (dev.kyoki.unbound.pager.CanonicalSkyRoofIndex)columnsField.get(backend);
            var owner = dev.kyoki.unbound.spatial.LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), pos.x, 100, pos.z);
            byte[] summary = new byte[256]; summary[8 + 8 * 16] = 16;
            index.replace(owner, summary);
            assertEquals(CanonicalBeacon.Result.UNKNOWN, store.beaconStep(frame, pos, 8, 8, 16, null).result());
            assertThrows(java.io.IOException.class, () -> store.savedBeaconGeometry(frame, pos, owner.y()),
                    "a recorded roof without BODY cannot permit procedural or cached-boundary fallback");
            index.replaceBody(owner, NbtPayload.encode(new net.minecraft.nbt.NbtCompound()), new byte[0], summary);
            assertThrows(java.io.IOException.class, () -> store.savedBeaconGeometry(frame, pos, owner.y()),
                    "an uncertain indexed BODY must fail, never permit a pristine fallback");
        }
    }

    @Test void pendingStampedWriteClosesAnOpenLeaseBeforeActorOrDiskPublicationAndFailureStaysClosed() throws Exception {
        var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3);
        Path dimension = directory.resolve("dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512);
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            var io = new CanonicalIo(store);
            var read = io.beaconStep(frame, pos, 8, 8, 16, null, null, io::release);
            assertEquals(CanonicalBeacon.Result.OPEN, read.page().result());
            assertTrue(read.lease().usable(frame, pos));
            var remote = frame.movedPages(8);
            var roof = CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 0);
            roof.putString(CanonicalTickMetadata.STORAGE_FRAME, remote.toJson(dimension));
            var queued = new java.util.ArrayList<java.util.concurrent.Callable<Void>>();
            var saving = io.enqueueWrite(frame, pos, roof, task -> {
                queued.add(task); return java.util.concurrent.CompletableFuture.completedFuture(null);
            });
            assertFalse(read.lease().usable(frame, pos), "pending input must close authority before the IO lane even admits it");
            assertFalse(saving.isDone());
            queued.remove(0).call(); io.writeNext(); saving.join();
            var blocked = io.beaconStep(frame, pos, 8, 8, 16, null, null, io::release);
            assertEquals(CanonicalBeacon.Result.BLOCKED, blocked.page().result());
            read.lease().close(); blocked.lease().close();
            var fresh = io.beaconStep(frame, new ChunkPos(3, -3), 8, 8, 16, null, null, io::release);
            assertEquals(CanonicalBeacon.Result.OPEN, fresh.page().result());
            assertThrows(java.io.IOException.class, () -> io.write(frame, new ChunkPos(3, -3), null));
            assertFalse(fresh.lease().usable(frame, new ChunkPos(3, -3)), "failed deletion cannot leave a previously open beam trusted");
            fresh.lease().close();
        }
    }

    @Test void authoritativeSavedAirOverridesBothCachedBoundaryAndProceduralFallback() throws Exception {
        var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3); var remote = frame.movedPages(16);
        Path dimension = directory.resolve("dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, -256, 512);
        try (var store = UnboundStorage.forDirectory(dimension.resolve("region"), false).orElseThrow()) {
            store.writeCaptured(remote, pos, CanonicalWindowStorageTest.terrain(pos, "minecraft:air", 0));
            var io = new CanonicalIo(store);
            var section = dev.kyoki.unbound.spatial.LogicalSectionKey.inFrame(remote.origin(), remote.verticalOrigin(), pos.x, 0, pos.z).y();
            var body = io.beaconBody(frame, pos, section, null, io::release);
            assertTrue(body.geometry().isPresent(), "saved AIR is a real exact BODY owner");
            var stone = CanonicalWindowStorageTest.terrain(pos, "minecraft:stone", 0).getList("sections", net.minecraft.nbt.NbtElement.COMPOUND_TYPE).getCompound(1).getCompound("block_states");
            var resolved = CanonicalBeaconGeometry.resolve(body.geometry(), stone, () -> { throw new AssertionError("known saved AIR must never regenerate"); });
            assertTrue(resolved.get(8, 8, 8).isAir()); body.lease().close();
        }
    }

    @Test void preparedLowerBaseCellsRoundTripAsRelativeNativeBlockStatesForClientLevelComputation() throws Exception {
        var frame = FrameState.zero(SPACE); var pos = new net.minecraft.util.math.BlockPos(-640, -255, 640);
        var states = new net.minecraft.block.BlockState[4 * 81];
        for (int depth = 2; depth <= 4; depth++) for (int dx = -depth; dx <= depth; dx++) for (int dz = -depth; dz <= depth; dz++)
            states[CanonicalBeaconGeometry.index(dx, depth, dz)] = net.minecraft.block.Blocks.IRON_BLOCK.getDefaultState();
        var base = new CanonicalBeaconGeometry.Base(frame, pos, states, java.util.List.of());
        var server = new CanonicalBeacon.State();
        var field = CanonicalBeacon.State.class.getDeclaredField("base"); field.setAccessible(true); field.set(server, base);
        var nbt = new net.minecraft.nbt.NbtCompound(); server.writeBase(nbt);
        assertEquals(155, nbt.getList("unbound_beacon_base", net.minecraft.nbt.NbtElement.COMPOUND_TYPE).size());
        var client = new CanonicalBeacon.State(); client.clientValue(true, true); client.readBase(nbt);
        assertTrue(client.baseAvailable(true)); assertTrue(client.clientAllows());
        for (int depth = 2; depth <= 4; depth++) for (int dx = -depth; dx <= depth; dx++) for (int dz = -depth; dz <= depth; dz++)
            assertTrue(client.baseState(true, dx, depth, dz).isOf(net.minecraft.block.Blocks.IRON_BLOCK));
        assertNull(client.baseState(true, 0, 1, 0), "the in-window first layer remains native world geometry");
        nbt.getList("unbound_beacon_base", net.minecraft.nbt.NbtElement.COMPOUND_TYPE).getCompound(0).putInt("offset", -1);
        client.readBase(nbt); assertFalse(client.clientAllows()); assertFalse(client.baseAvailable(true));
    }

    @Test void onlyAnalyticallyVoidExteriorCanCertifyOpenAndLogicalYStaysExact() {
        var zero = FrameState.zero(SPACE);
        assertTrue(CanonicalBeacon.voidAbove(VerticalTerrain.Profile.OVERWORLD, 320, zero, 768));
        assertTrue(CanonicalBeacon.voidAbove(VerticalTerrain.Profile.END, 256, zero, 768));
        assertFalse(CanonicalBeacon.voidAbove(VerticalTerrain.Profile.OVERWORLD, 320, zero.movedPages(-8), 768));
        assertFalse(CanonicalBeacon.voidAbove(VerticalTerrain.Profile.AMPLIFIED, 320, zero, 768));
        assertFalse(CanonicalBeacon.voidAbove(VerticalTerrain.Profile.NETHER, 128, zero, 768));
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var positive = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge, 7);
        assertTrue(CanonicalBeacon.voidAbove(VerticalTerrain.Profile.OVERWORLD, 320, positive, 768));
    }
}
