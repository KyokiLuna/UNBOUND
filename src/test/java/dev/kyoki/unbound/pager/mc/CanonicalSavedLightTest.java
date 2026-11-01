package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.CanonicalSkyRoofIndex;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class CanonicalSavedLightTest {
    @Test void reuseRequiresEveryExactNativeOwnerGeometryProofAndPresence() {
        var states = new HashMap<Long, CanonicalSavedLight.State>(); var center = new ChunkPos(2, -3);
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++)
            states.put(ChunkPos.toLong(x, z), new CanonicalSavedLight.State(new Object(), new Object(), new Object(), true));
        CanonicalSavedLight.Source source = (x, z) -> states.get(ChunkPos.toLong(x, z));
        Object target = states.get(center.toLong()).owner();
        var fence = CanonicalSavedLight.Fence.capture(center, target, source);
        assertNotNull(fence); assertTrue(fence.unchanged(source));
        assertNull(CanonicalSavedLight.Fence.capture(center, new Object(), source), "another passed target cannot substitute for the published owner");
        for (var key : states.keySet().toArray(new Long[0])) {
            var before = states.get(key);
            for (var changed : new CanonicalSavedLight.State[]{
                    new CanonicalSavedLight.State(new Object(), before.geometry(), before.proof(), true),
                    new CanonicalSavedLight.State(before.owner(), new Object(), before.proof(), true),
                    new CanonicalSavedLight.State(before.owner(), before.geometry(), new Object(), true),
                    new CanonicalSavedLight.State(before.owner(), before.geometry(), null, true),
                    new CanonicalSavedLight.State(before.owner(), before.geometry(), before.proof(), false)}) {
                states.put(key, changed); assertFalse(fence.unchanged(source));
            }
            states.remove(key); assertFalse(fence.unchanged(source));
            assertNull(CanonicalSavedLight.Fence.capture(center, target, source), "an uncertain or missing owner retains native reconciliation");
            states.put(key, before); assertTrue(fence.unchanged(source));
        }
    }

    @Test void leasesRejectBusyFailedTargetOrChangedSemanticWritesAndCloseExactlyOnce() {
        var frame = FrameState.zero(new SpaceId("unbound:overworld")); var pos = new ChunkPos(2, -3);
        var target = frame.chunkKey(pos.x, pos.z); var neighbor = frame.chunkKey(pos.x + 1, pos.z);
        var old = new CanonicalSkyRoofIndex.Revisions(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var release = new AtomicInteger();
        var lease = new CanonicalSavedLight.Lease(frame, pos, target, Map.of(target, old, neighbor, old), unused -> release.incrementAndGet());
        assertTrue(lease.usable(frame, pos)); assertFalse(lease.usable(frame.movedPages(1), pos));
        assertFalse(lease.usable(frame, new ChunkPos(pos.x + 1, pos.z)));
        lease.beginWrite(neighbor); assertFalse(lease.usable(frame, pos));
        lease.endWrite(neighbor, new CanonicalSkyRoofIndex.Revisions(UUID.randomUUID(), old.sky(), old.geometry()));
        assertTrue(lease.usable(frame, pos), "a completed metadata-only neighbor write preserves the exact source geometry");
        lease.beginWrite(neighbor); lease.endWrite(neighbor, new CanonicalSkyRoofIndex.Revisions(old.body(), UUID.randomUUID(), old.geometry()));
        assertFalse(lease.usable(frame, pos)); lease.close(); lease.close(); assertEquals(1, release.get());
        var targetWrite = new CanonicalSavedLight.Lease(frame, pos, target, Map.of(target, old), unused -> { });
        targetWrite.beginWrite(target); targetWrite.endWrite(target, old); assertFalse(targetWrite.usable(frame, pos));
        var failed = new CanonicalSavedLight.Lease(frame, pos, target, Map.of(neighbor, old), unused -> { });
        failed.beginWrite(neighbor); failed.endWrite(neighbor, null); assertFalse(failed.usable(frame, pos));
    }
}
