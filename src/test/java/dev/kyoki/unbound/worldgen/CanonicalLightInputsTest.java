package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.pager.mc.CanonicalLightInputs;
import java.util.HashMap;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class CanonicalLightInputsTest {
    @Test void unsavedGeometryChangesCannotHideBehindUnchangedDiskOrRestoredAuthority() {
        var states = new HashMap<Long, CanonicalLightInputs.State>(); var center = new ChunkPos(20, 20);
        var neighbor = new ChunkPos(19, 21); Object geometry = new Object();
        CanonicalLightInputs.Source live = (x, z) -> states.get(ChunkPos.toLong(x, z));
        states.put(neighbor.toLong(), new CanonicalLightInputs.State(geometry, true));
        var before = CanonicalLightInputs.capture(center, live);
        assertTrue(before.unchanged(live));
        Object edit = new Object(); states.put(neighbor.toLong(), new CanonicalLightInputs.State(edit, false));
        assertFalse(before.unchanged(live), "an unsaved neighboring edit changes live input before its disk revision changes");
        states.put(neighbor.toLong(), new CanonicalLightInputs.State(edit, true));
        assertFalse(before.unchanged(live), "later authority cannot certify a LIGHT stage computed against the old geometry token");
        assertTrue(CanonicalLightInputs.capture(center, live).unchanged(live));
    }

    @Test void unknownFullOwnersRemainConservativeWhileUnfinishedPristineInputsCanComplete() {
        var states = new HashMap<Long, CanonicalLightInputs.State>(); var center = new ChunkPos(20, 20);
        CanonicalLightInputs.Source live = (x, z) -> states.get(ChunkPos.toLong(x, z));
        var unfinished = CanonicalLightInputs.capture(center, live);
        states.put(center.toLong(), new CanonicalLightInputs.State(new Object(), true));
        assertTrue(unfinished.unchanged(live), "a deterministic Proto may finish native LIGHT with trusted authority");
        var unknown = new ChunkPos(21, 20); Object geometry = new Object();
        states.put(unknown.toLong(), new CanonicalLightInputs.State(geometry, false));
        assertFalse(unfinished.unchanged(live));
        var capturedUnknown = CanonicalLightInputs.capture(center, live);
        states.put(unknown.toLong(), new CanonicalLightInputs.State(geometry, true));
        assertFalse(capturedUnknown.unchanged(live), "a stage initially using an unknown FULL neighbor is never retroactively certified");
    }

    @Test void allEightNeighborsAreCheckedAndUnrelatedChangesDoNotInvalidateTheStage() {
        var states = new HashMap<Long, CanonicalLightInputs.State>(); var center = new ChunkPos(20, 20);
        CanonicalLightInputs.Source live = (x, z) -> states.get(ChunkPos.toLong(x, z));
        for (int z = 19; z <= 21; z++) for (int x = 19; x <= 21; x++)
            states.put(ChunkPos.toLong(x, z), new CanonicalLightInputs.State(new Object(), true));
        var before = CanonicalLightInputs.capture(center, live);
        states.put(ChunkPos.toLong(100, 100), new CanonicalLightInputs.State(new Object(), false));
        assertTrue(before.unchanged(live));
        for (int z = 19; z <= 21; z++) for (int x = 19; x <= 21; x++) {
            var snapshot = CanonicalLightInputs.capture(center, live);
            var saved = states.remove(ChunkPos.toLong(x, z));
            assertFalse(snapshot.unchanged(live), "a disappeared/replaced live owner must be re-evaluated");
            states.put(ChunkPos.toLong(x, z), saved);
        }
    }
}
