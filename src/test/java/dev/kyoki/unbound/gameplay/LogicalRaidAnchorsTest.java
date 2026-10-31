package dev.kyoki.unbound.gameplay;

import static dev.kyoki.unbound.gameplay.LogicalRaidAnchors.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogicalRaidAnchorsTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void nativeUpdatesAndSignedFramesRetainTheSameExactSlotsIncludingSymbolicPageY() {
        var huge = ExactInteger.parse("2^(10^100)");
        var before = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        var source = Map.of(CENTER, new BlockPos(131073, 300, -131070), SPAWN, new BlockPos(131075, 301, -131069));
        var state = new State(); state.created(before, source);
        var center = state.address(CENTER); var spawn = state.address(SPAWN);
        var after = before.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        var moved = state.project(after, -768, 768, source).orElseThrow();
        assertEquals(new BlockPos(1, 44, 2), moved.get(CENTER));
        assertEquals(new BlockPos(3, 45, 3), moved.get(SPAWN));
        assertEquals(center, state.address(CENTER)); assertEquals(spawn, state.address(SPAWN));

        // The native raid moves its center and recalculates its spawn within the installed frame.
        var updated = Map.of(CENTER, new BlockPos(5, 50, 7), SPAWN, new BlockPos(8, 51, 9));
        state.observe(updated);
        assertEquals(after.capture(5, 50, 7), state.address(CENTER));
        assertEquals(after.capture(8, 51, 9), state.address(SPAWN));
        var returned = state.project(before, -768, 768, updated).orElseThrow();
        assertEquals(new BlockPos(131077, 306, -131065), returned.get(CENTER));
        assertEquals(new BlockPos(131080, 307, -131063), returned.get(SPAWN));
    }

    @Test void suspendedRaidCannotCaptureAnUnrelatedReusedNativeSlotAndReturnsWithoutLosingItsSpawn() {
        var before = FrameState.zero(SPACE); var away = before.movedPages(20);
        var source = Map.of(CENTER, new BlockPos(5, 300, 7), SPAWN, new BlockPos(8, 301, 9));
        var outgoing = new State(); outgoing.created(before, source);
        var center = outgoing.address(CENTER); var spawn = outgoing.address(SPAWN);
        assertTrue(outgoing.project(away, -768, 768, source).isEmpty());
        assertTrue(outgoing.project(FrameState.zero(new SpaceId("unbound:the_nether")), -768, 768, source).isEmpty());
        assertTrue(outgoing.project(null, -768, 768, source).isEmpty());
        var incoming = new State(); incoming.created(away, source);
        assertNotEquals(center, incoming.address(CENTER));
        assertEquals(center, outgoing.address(CENTER)); assertEquals(spawn, outgoing.address(SPAWN));
        assertEquals(source, outgoing.project(before, -768, 768, source).orElseThrow());
        assertEquals(source, incoming.project(away, -768, 768, source).orElseThrow());
    }

    @Test void durablePagedAndSymbolicAddressesReopenWithoutKnowingTheCurrentFrameOrBindingNativeSavedCoordinates() {
        var dense = ExactInteger.parse("9".repeat(4000)); var symbolic = ExactInteger.parse("2^(10^100)");
        var before = new FrameState(new SimulationOrigin(SPACE, dense, dense.negate()), symbolic.negate(), 7);
        var source = Map.of(CENTER, new BlockPos(-21, 300, 17), SPAWN, new BlockPos(-20, 301, 19));
        var state = new State(); state.store(new PagedValueStore(directory)); state.created(before, source);
        var root = new NbtCompound(); state.write(root);
        assertTrue(GameplayAddressPersistence.isReference(root.getCompound(TAG).getCompound("slots").getByteArray(CENTER)));
        var reopened = new State(); reopened.store(new PagedValueStore(directory)); reopened.read(root);
        var untrustedNativeSaveCoordinates = Map.of(CENTER, new BlockPos(999, 0, 999));
        assertTrue(reopened.project(before.movedPages(10), -768, 768, untrustedNativeSaveCoordinates).isEmpty());
        assertEquals(state.address(CENTER), reopened.address(CENTER));
        assertEquals(source, reopened.project(before, -768, 768, untrustedNativeSaveCoordinates).orElseThrow());
        // Native clearing of the optional cached spawn is an update, not a permanently retained ghost.
        reopened.observe(Map.of(CENTER, source.get(CENTER)));
        var resaved = new NbtCompound(); reopened.write(resaved);
        assertFalse(resaved.getCompound(TAG).getCompound("slots").contains(SPAWN));
    }

    @Test void missingOrFutureMetadataIsPreservedWithoutGuessingOwnershipAndMutableInputsAreSnapshotted() {
        var frame = FrameState.zero(SPACE); var mutable = new BlockPos.Mutable(3, 300, 5);
        var source = new LinkedHashMap<String, BlockPos>(); source.put(CENTER, mutable);
        var owned = new State(); owned.created(frame, source); var exact = owned.address(CENTER);
        mutable.set(30, 400, 50);
        // A projected view is immutable even when a caller supplied a mutable native block position.
        var projected = owned.project(frame, -768, 768, Map.of(CENTER, new BlockPos(3, 300, 5))).orElseThrow();
        assertEquals(new BlockPos(3, 300, 5), projected.get(CENTER)); assertEquals(exact, owned.address(CENTER));

        var legacy = new State(); legacy.read(new NbtCompound());
        assertFalse(legacy.trusted()); assertTrue(legacy.project(frame, -768, 768, source).isEmpty());
        var saved = new NbtCompound(); legacy.write(saved); assertFalse(saved.contains(TAG));
        var future = new NbtCompound(); future.putInt("format", 9); future.putString("future", "untouched");
        var futureRoot = new NbtCompound(); futureRoot.put(TAG, future);
        var unknown = new State(); unknown.read(futureRoot);
        assertFalse(unknown.trusted()); assertTrue(unknown.project(frame, -768, 768, source).isEmpty());
        var returned = new NbtCompound(); unknown.write(returned);
        assertEquals(future, returned.getCompound(TAG)); assertTrue(returned.contains(TAG, NbtElement.COMPOUND_TYPE));
    }
}
