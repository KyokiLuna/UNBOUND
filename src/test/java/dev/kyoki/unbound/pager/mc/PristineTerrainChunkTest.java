package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.spatial.SpaceId;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PristineTerrainChunkTest {
    private static final FrameState FRAME = FrameState.zero(new SpaceId("unbound:terrain_test"));
    @TempDir Path scratch;

    @Test void anObservedFirstSaveNeverCreatesItsOwnBaseline() {
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        assertFalse(cache.matches(null, FRAME, snapshot(), true));
        var baseline = cache.capture(FRAME, snapshot(), true);
        assertTrue(cache.matches(baseline, FRAME, snapshot(), true));
        var edited = snapshot(); edited.putString("blocks", "player diamond");
        assertFalse(cache.matches(baseline, FRAME, edited, true));
        assertFalse(cache.matches(baseline, FRAME, snapshot(), true), "a changed chunk stays uncertain, even if later reverted");
    }

    @Test void metadataPolicyIgnoresOnlySerializationTimeAndTheStorageStamp() {
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        var baseline = cache.capture(FRAME, snapshot(), true);
        var later = snapshot(); later.putLong("LastUpdate", 999); later.putIntArray("unbound_wchunk", new int[]{2, 3});
        assertTrue(cache.matches(baseline, FRAME, later, true));
        later.putLong("InhabitedTime", 1);
        assertFalse(cache.matches(baseline, FRAME, later, true));
    }

    @Test void generatedOrSeparatelyStoredEntitiesAndUnknownFramesPersist() {
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        assertNull(cache.capture(FRAME, snapshot(), false), "generated entities would respawn when terrain regenerates");
        var baseline = cache.capture(FRAME, snapshot(), true);
        assertFalse(cache.matches(baseline, FRAME, snapshot(), false), "hidden or pending entity storage is not empty proof");
        assertFalse(cache.matches(baseline, FRAME.moved(BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO), snapshot(), true));
    }

    @Test void postprocessingRefreshRequiresAnUnchangedPreAccessSnapshotAndRunsOnce() {
        var cache = new PristineTerrainChunk.Baselines(3, 100000);
        var baseline = cache.capture(FRAME, snapshot(), true);
        assertTrue(cache.beginPostProcessing(baseline, FRAME, snapshot()));
        var processed = snapshot(); processed.putString("post", "drained");
        cache.finishPostProcessing(baseline, FRAME, processed);
        assertTrue(cache.matches(baseline, FRAME, processed, true));
        assertFalse(cache.beginPostProcessing(baseline, FRAME, processed), "later gameplay must never become a new baseline");

        var unsafe = cache.capture(FRAME, snapshot(), true);
        var edited = snapshot(); edited.putString("blocks", "edited before postprocessing");
        assertFalse(cache.beginPostProcessing(unsafe, FRAME, edited));
        cache.finishPostProcessing(unsafe, FRAME, edited);
        assertFalse(cache.matches(unsafe, FRAME, edited, true));
    }

    @Test void evictionAndOversizedSnapshotsPersistRatherThanRegenerate() {
        var cache = new PristineTerrainChunk.Baselines(1, 100000);
        var old = cache.capture(FRAME, snapshot(), true);
        var latest = cache.capture(FRAME, snapshot(), true);
        assertFalse(cache.matches(old, FRAME, snapshot(), true));
        assertTrue(cache.matches(latest, FRAME, snapshot(), true));
        assertNull(new PristineTerrainChunk.Baselines(2, 1).capture(FRAME, snapshot(), true));
    }

    @Test void realStorageRequiresTheExactApprovedSerializationAndRejectsTampering() throws Exception {
        Path directory = scratch.resolve("dimensions/unbound/terrain_test/region");
        try (var storage = UnboundStorage.forDirectory(directory, true).orElseThrow()) {
            var live = FrameRegistry.existing(directory.getParent());
            FrameState frame = live.state();
            PristineVoidChunk.registerGenerator(live, UnboundStorage.WORLDGEN_VERSION, -64, 320);
            var cache = new PristineTerrainChunk.Baselines(2, 100000);
            var token = cache.capture(frame, snapshot(), true);
            var candidate = new PristineTerrainChunk.Candidate(new WeakReference<>(live), frame, frame.chunkKey(2, 3), cache, token);
            var pristine = snapshot();
            storage.write(new ChunkPos(2, 3), pristine); storage.sync();
            assertNotNull(storage.read(new ChunkPos(2, 3)), "first save alone is not proof");
            PristineTerrainChunk.approve(candidate, pristine);
            storage.write(new ChunkPos(2, 3), pristine); storage.sync();
            assertNull(storage.read(new ChunkPos(2, 3)));
            try (var files = Files.walk(storage.root())) { assertEquals(0, files.filter(p -> p.toString().endsWith(".ubr")).count()); }
            storage.write(new ChunkPos(2, 3), pristine.copy()); storage.sync();
            assertNotNull(storage.read(new ChunkPos(2, 3)), "a different serialization must get its own proof");
            var edited = snapshot(); PristineTerrainChunk.approve(candidate, edited); edited.putString("blocks", "late edit");
            storage.write(new ChunkPos(2, 3), edited); storage.sync();
            assertEquals("late edit", storage.read(new ChunkPos(2, 3)).getString("blocks"));
        }
    }

    private static NbtCompound snapshot() {
        var nbt = new NbtCompound();
        nbt.putInt("xPos", 2); nbt.putInt("zPos", 3); nbt.putLong("LastUpdate", 1); nbt.putLong("InhabitedTime", 0);
        nbt.putString("blocks", "generated stone and grass"); nbt.putString("post", "pending generated work");
        return nbt;
    }
}
