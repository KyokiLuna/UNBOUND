package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalProximity;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

class LogicalWorldSpawnTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void exactNativeViewFollowsSignedSymbolicFramesAndPageOffsetsWithoutLosingAngleOrAuthority() {
        var huge = ExactInteger.parse("2^(10^100)");
        var source = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        var anchor = new GameplayAnchors.Anchor(source.capture(131073, 300, -131070), 13, true);
        var target = source.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        var view = LogicalWorldSpawn.view(target, anchor, BlockPos.ORIGIN, -768, 768);
        assertTrue(view.exact()); assertEquals(new BlockPos(1, 44, 2), view.position()); assertEquals(13, view.angle());
        assertEquals(source.capture(131073, 300, -131070), anchor.position());
        assertEquals(new BlockPos(131073, 300, -131070), LogicalWorldSpawn.view(source, anchor, BlockPos.ORIGIN, -768, 768).position());
    }

    @Test void remoteNativeConstructorViewIsExplicitlyInexactAndNeverNarrowsTheLogicalSpawn() {
        var frame = FrameState.zero(SPACE);
        var far = frame.moved(ExactInteger.parse("2^(10^100)"), ExactInteger.ZERO, ExactInteger.ZERO).movedPages(1000000);
        var anchor = new GameplayAnchors.Anchor(far.capture(11, 300, 13), 41, true);
        var view = LogicalWorldSpawn.view(frame, anchor, new BlockPos(Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE), -768, 768);
        assertFalse(view.exact()); assertEquals(41, view.angle());
        assertEquals(new BlockPos(PhysicalPosition.HORIZONTAL_LIMIT - 1, -768, -PhysicalPosition.HORIZONTAL_LIMIT + 1), view.position());
        assertEquals(far.capture(11, 300, 13), anchor.position());
        assertFalse(LogicalProximity.within(anchor.position(), frame.capture(view.position().getX(), view.position().getY(), view.position().getZ()), 24));
        assertTrue(LogicalWorldSpawn.view(far, anchor, BlockPos.ORIGIN, -768, 768).exact());
    }

    @Test void exactSpawnExclusionHandlesNativeRadiusBoundaryAndAnOwnerJustOutsideTheBuildWindow() {
        var frame = FrameState.zero(SPACE); var spawn = new GameplayAnchors.Anchor(frame.capture(0, 770, 0), 0, true);
        assertFalse(LogicalWorldSpawn.view(frame, spawn, BlockPos.ORIGIN, -768, 768).exact());
        assertTrue(LogicalProximity.within(spawn.position(), frame.capture(0.5, 760, 0.5), 24));
        assertFalse(LogicalProximity.within(frame.capture(0, 0, 0), frame.capture(24, 0, 0), 24));
        assertTrue(LogicalProximity.within(frame.capture(0, 0, 0), frame.capture(23.5, 0, 0.5), 24));
        assertFalse(LogicalProximity.within(frame.capture(0, 0, 0), FrameState.zero(new SpaceId("unbound:the_nether")).capture(0, 0, 0), 24));
    }

    @Test void spawnBlockCenterMatchesActualNativeStrictSphereAtSignedAxisBoundariesInNearAndSymbolicFrames() {
        var huge = ExactInteger.parse("2^(10^100)");
        var near = FrameState.zero(SPACE);
        var far = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        for (var frame : java.util.List.of(near, far)) for (int sign : new int[]{-1, 1}) {
            var block = new BlockPos(-17, sign * 300, -9);
            var anchor = frame.capture(block.getX(), block.getY(), block.getZ());
            for (double delta : new double[]{23.6, 24.0, 24.4}) for (int axis = 0; axis < 3; axis++) {
                var at = new Vec3d(block.getX() + 0.5 + (axis == 0 ? sign * delta : 0),
                        block.getY() + 0.5 + (axis == 1 ? sign * delta : 0),
                        block.getZ() + 0.5 + (axis == 2 ? sign * delta : 0));
                boolean expected = block.isWithinDistance(at, 24);
                assertEquals(delta < 24, expected, "actual native strict sphere excludes its exact24-block boundary");
                assertEquals(expected, LogicalProximity.withinBlockCenter(anchor, frame.capture(at.x, at.y, at.z), 24),
                        "logical center must agree with native across signed XYZ and symbolic/page origins");
                // Also retain corner-relative goldens: +24.4 is only23.9 from the block center.
                var cornerRelative = new Vec3d(block.getX() + delta, block.getY() + 0.5, block.getZ() + 0.5);
                assertTrue(block.isWithinDistance(cornerRelative, 24));
                assertEquals(block.isWithinDistance(cornerRelative, 24),
                        LogicalProximity.withinBlockCenter(anchor, frame.capture(cornerRelative.x, cornerRelative.y, cornerRelative.z), 24));
            }
        }
    }

    @Test void spawnHotPathRejectsRemoteSectorsAndKeepsAnAdjacentSectorInRange() {
        var sector = ExactInteger.pow2(ExactInteger.of(2147483630L));
        var far = new FrameState(new SimulationOrigin(SPACE, sector, sector.negate()), ExactInteger.ZERO, 7);
        var remote = FrameState.zero(SPACE).capture(0, 0, 0);
        assertFalse(LogicalProximity.withinBlockCenter(remote, far.origin(), far.verticalOrigin(),
                -61_402.5, 81, 175.5, 24));
        var acrossBoundary = far.capture(131073, 260, -1);
        assertTrue(LogicalProximity.withinBlockCenter(acrossBoundary, far.origin(), far.verticalOrigin(),
                131071.5, 256.5, 0.5, 24));
        assertFalse(LogicalProximity.withinBlockCenter(acrossBoundary, far.origin(), far.verticalOrigin(),
                131049.5, 260.5, -0.5, 24));
    }
}
