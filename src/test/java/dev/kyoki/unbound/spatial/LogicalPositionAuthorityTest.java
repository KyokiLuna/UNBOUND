package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LogicalPositionAuthorityTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final SimulationOrigin ZERO = SimulationOrigin.zero(SPACE);

    @Test void initialBindingRetainsExactNegativeAndSubnormalBinaryValues() {
        for (double coordinate : new double[]{Double.MIN_VALUE, -Double.MIN_VALUE, -1e-100, -.1, .1,
                Math.nextUp(-30_000_000.0), -8192.25, 8192.25}) {
            PhysicalPosition physical = new PhysicalPosition(coordinate, 64, -coordinate);
            var authority = LogicalPositionAuthority.bind(ZERO, physical);
            assertEquals(physical, authority.physical());
            assertExact(new BigDecimal(coordinate), authority.logical().x());
            assertExact(new BigDecimal(-coordinate), authority.logical().z());
            assertTrue(authority.logical().x().fraction().toBigDecimalExact().signum() >= 0);
            assertTrue(authority.logical().x().fraction().toBigDecimalExact().compareTo(BigDecimal.ONE) < 0);
        }
    }

    @Test void ordinaryMovementUsesDifferenceOfExactDoublesRatherThanRoundedDifference() {
        PhysicalPosition before = new PhysicalPosition(Double.MIN_VALUE, 64, -Double.MIN_VALUE);
        PhysicalPosition after = new PhysicalPosition(1, 65, -1);
        assertNotEquals(new BigDecimal(after.x()).subtract(new BigDecimal(before.x())),
                new BigDecimal(after.x() - before.x()));
        var initial = LogicalPositionAuthority.bind(ZERO, before);
        var moved = initial.move(ZERO, before, after);
        assertExact(BigDecimal.ONE, moved.logical().x());
        assertExact(BigDecimal.ONE.negate(), moved.logical().z());
        assertEquals(65, moved.logical().y());
        assertEquals(after, moved.physical());
        assertEquals(initial.logical(), moved.move(ZERO, after, before).logical());
        assertEquals(before, initial.physical());
    }

    @Test void roundedRebaseDoesNotDiscardSubnormalOrNegativeLogicalAuthority() {
        for (double coordinate : new double[]{Double.MIN_VALUE, -Double.MIN_VALUE, .1, -.1}) {
            var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(coordinate, 64, -coordinate));
            var plan = plan(ZERO, FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
            var rebased = initial.rebase(plan, initial.physical());
            assertSame(initial.logical(), rebased.logical());
            assertEquals(NativePositionProjection.project(plan.after(), initial.logical()), rebased.physical());
            assertNotEquals(initial.logical(), plan.after().toLogical(rebased.physical()));
        }
    }

    @Test void movementAfterRoundedRebaseAddsOnlyObservedNativeDelta() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(Double.MIN_VALUE, 64, -Double.MIN_VALUE));
        var rebased = initial.rebase(plan(ZERO, FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS), initial.physical());
        PhysicalPosition next = new PhysicalPosition(Math.nextUp(rebased.physical().x()), 63,
                Math.nextDown(rebased.physical().z()));
        var moved = rebased.move(rebased.frame(), rebased.physical(), next);
        assertExact(new BigDecimal(Double.MIN_VALUE).add(new BigDecimal(next.x())
                .subtract(new BigDecimal(rebased.physical().x()))), moved.logical().x());
        assertExact(new BigDecimal(-Double.MIN_VALUE).add(new BigDecimal(next.z())
                .subtract(new BigDecimal(rebased.physical().z()))), moved.logical().z());
        assertNotEquals(rebased.frame().toLogical(next), moved.logical());
        assertEquals(next, moved.physical());
    }

    @Test void movementCanExposeRetainedProjectionResidualWithoutBeingStale() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(Double.MIN_VALUE, 64, 0));
        var rebased = initial.rebase(plan(ZERO, FrameConstants.SECTOR_BLOCKS, 0), initial.physical());
        var next = new PhysicalPosition(0, 64, 0);
        var moved = rebased.move(rebased.frame(), rebased.physical(), next);
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS).add(new BigDecimal(Double.MIN_VALUE)), moved.logical().x());
        assertNotEquals(moved.frame().toPhysical(moved.logical()), moved.physical());
        assertDoesNotThrow(() -> moved.requireCurrent(moved.frame(), next));
        assertDoesNotThrow(moved::requireNativeBlockProjection);
        var recentered = moved.rebase(plan(moved.frame(), -FrameConstants.SECTOR_BLOCKS, 0), next);
        assertSame(moved.logical(), recentered.logical());
        assertEquals(ZERO.toPhysical(moved.logical()), recentered.physical());
    }

    @Test void negativeSubnormalProjectionPreservesItsNativeBlockIdentity() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(-Double.MIN_VALUE, 64, 0));
        assertDoesNotThrow(initial::requireNativeBlockProjection);
        var rounded = initial.rebase(plan(ZERO, FrameConstants.SECTOR_BLOCKS, 0), initial.physical());
        assertSame(initial.logical(), rounded.logical());
        assertEquals(-(double) FrameConstants.SECTOR_BLOCKS, rounded.frame().toPhysical(rounded.logical()).x());
        assertEquals(Math.nextDown(-(double) FrameConstants.SECTOR_BLOCKS), rounded.physical().x());
        assertEquals(BigInteger.valueOf(-1), rounded.logical().x().absoluteBlock().toBigIntegerExact());
        assertDoesNotThrow(rounded::requireNativeBlockProjection);
    }

    @Test void laterTinyNativeDeltaCanCrossAnotherBlockWhileExactLogicalDeltaIsRetained() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(Double.MIN_VALUE, 64, 0));
        var rounded = initial.rebase(plan(ZERO, FrameConstants.SECTOR_BLOCKS, 0), initial.physical());
        assertDoesNotThrow(rounded::requireNativeBlockProjection);
        var zero = rounded.move(rounded.frame(), rounded.physical(), new PhysicalPosition(0, 64, 0));
        assertDoesNotThrow(zero::requireNativeBlockProjection);
        var next = zero.move(zero.frame(), zero.physical(), new PhysicalPosition(-Double.MIN_VALUE, 64, 0));
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS), next.logical().x());
        assertEquals(-Double.MIN_VALUE, next.physical().x());
        assertThrows(IllegalStateException.class, next::requireNativeBlockProjection);
    }

    @Test void repeatedInverseRebasesRecoverOriginalProjectionAndExactAuthority() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(.1, -64, -Double.MIN_VALUE));
        var current = initial;
        for (int i = 0; i < 128; i++) {
            current = current.rebase(plan(current.frame(), FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS), current.physical());
            current = current.rebase(plan(current.frame(), -FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS), current.physical());
            assertSame(initial.logical(), current.logical());
            assertEquals(initial.physical(), current.physical());
            assertEquals(ZERO, current.frame());
        }
    }

    @Test void beyond64BitFramesPreserveExactMovementAndInverseRebases() {
        BigInteger remote = BigInteger.ONE.shiftLeft(512).add(BigInteger.valueOf(37));
        SimulationOrigin origin = new SimulationOrigin(SPACE, remote, remote.negate());
        PhysicalPosition before = new PhysicalPosition(-8191.75, 70, 8191.25);
        var initial = LogicalPositionAuthority.bind(origin, before);
        BigInteger originX = remote.multiply(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS));
        BigInteger originZ = remote.negate().multiply(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS));
        assertExact(new BigDecimal(originX).add(new BigDecimal(before.x())), initial.logical().x());
        assertExact(new BigDecimal(originZ).add(new BigDecimal(before.z())), initial.logical().z());
        var shifted = initial.rebase(plan(origin, -FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS), before);
        PhysicalPosition next = new PhysicalPosition(.5, 71, -.5);
        var moved = shifted.move(shifted.frame(), shifted.physical(), next);
        assertExact(exact(initial.logical().x()).add(new BigDecimal(next.x())
                .subtract(new BigDecimal(shifted.physical().x()))), moved.logical().x());
        assertExact(exact(initial.logical().z()).add(new BigDecimal(next.z())
                .subtract(new BigDecimal(shifted.physical().z()))), moved.logical().z());
        var inverse = moved.rebase(plan(moved.frame(), FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS), next);
        assertSame(moved.logical(), inverse.logical());
        assertEquals(origin, inverse.frame());
    }

    @Test void movementCanonicalizesNegativeBlockAndSectorCrossings() {
        for (double start : new double[]{-.1, -8191.75, 8191.75}) {
            PhysicalPosition before = new PhysicalPosition(start, 64, -start);
            var initial = LogicalPositionAuthority.bind(ZERO, before);
            for (double end : new double[]{-8192.25, -8192.1, -.25, 0, 8192.25}) {
                var next = new PhysicalPosition(end, 64, -end);
                var moved = initial.move(ZERO, before, next);
                assertExact(new BigDecimal(end), moved.logical().x());
                assertExact(new BigDecimal(-end), moved.logical().z());
                assertEquals(ZERO.toLogical(next), moved.logical());
            }
        }
    }

    @Test void savedExactAuthorityProjectsWithoutReplacingItsFractions() {
        BigInteger remote = BigInteger.TEN.pow(80).negate();
        SimulationOrigin frame = new SimulationOrigin(SPACE, remote, remote.negate());
        BigDecimal fraction = new BigDecimal("0.123456789012345678901234567890123456789");
        var logical = new LogicalPosition(SPACE, new LogicalAxis(remote, 0, fraction), 64,
                new LogicalAxis(remote.negate(), 8191, BigDecimal.ONE.subtract(fraction)));
        var restored = LogicalPositionAuthority.project(frame, logical);
        assertSame(logical, restored.logical());
        assertNotEquals(logical, frame.toLogical(restored.physical()));
        var moved = restored.move(frame, restored.physical(), new PhysicalPosition(.25, 64, 8191.75));
        assertExact(exact(logical.x()).add(new BigDecimal(.25)
                .subtract(new BigDecimal(restored.physical().x()))), moved.logical().x());
        assertSame(logical, restored.logical());
    }

    @Test void verticalOnlyMovementPreservesHorizontalAxisObjectsAndNativeY() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(.1, 64, -.1));
        var after = new PhysicalPosition(.1, -Double.MIN_VALUE, -.1);
        var moved = initial.move(ZERO, initial.physical(), after);
        assertSame(initial.logical().x(), moved.logical().x());
        assertSame(initial.logical().z(), moved.logical().z());
        assertEquals(after.y(), moved.logical().y());
    }

    @Test void noOpMovementRetainsOriginalAuthorityAfterFreshnessCheck() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(-0.0, -0.0, -0.0));
        assertSame(initial, initial.move(ZERO, initial.physical(), new PhysicalPosition(0, 0, 0)));
        assertThrows(IllegalStateException.class, () -> initial.move(ZERO.shifted(FrameConstants.SECTOR_BLOCKS, 0),
                initial.physical(), initial.physical()));
    }

    @Test void missedNativePositionWriteRefusesMovementAndRebase() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(.1, 64, .1));
        PhysicalPosition wrong = new PhysicalPosition(Math.nextUp(.1), 64, .1);
        assertThrows(IllegalStateException.class, () -> initial.move(ZERO, wrong, wrong));
        assertThrows(IllegalStateException.class, () -> initial.rebase(plan(ZERO, FrameConstants.SECTOR_BLOCKS, 0), wrong));
        assertEquals(new PhysicalPosition(.1, 64, .1), initial.physical());
        assertExact(new BigDecimal(.1), initial.logical().x());
    }

    @Test void staleFrameRefusesMovementAndRebaseEvenWithIdenticalPhysicalValues() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(0, 64, 0));
        var otherFrame = ZERO.shifted(FrameConstants.SECTOR_BLOCKS, 0);
        assertThrows(IllegalStateException.class, () -> initial.move(otherFrame,
                initial.physical(), new PhysicalPosition(1, 64, 0)));
        assertThrows(IllegalStateException.class, () -> initial.rebase(plan(otherFrame, FrameConstants.SECTOR_BLOCKS, 0), initial.physical()));
        assertEquals(ZERO, initial.frame());
    }

    @Test void crossSpaceUseRequiresSeparatelyValidatedTransferAuthority() {
        SimulationOrigin nether = SimulationOrigin.zero(new SpaceId("minecraft:the_nether"));
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(0, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> LogicalPositionAuthority.project(nether, initial.logical()));
        assertThrows(IllegalStateException.class, () -> initial.move(nether,
                initial.physical(), initial.physical()));
        assertThrows(IllegalStateException.class, () -> initial.rebase(plan(nether, FrameConstants.SECTOR_BLOCKS, 0), initial.physical()));
    }

    @Test void outOfWindowProjectionRefusesWithoutChangingSourceAuthority() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(-29_999_999, 64, 0));
        assertThrows(IllegalArgumentException.class,
                () -> initial.rebase(plan(ZERO, FrameConstants.SECTOR_BLOCKS, 0), initial.physical()));
        var tooFar = new LogicalPosition(SPACE, LogicalAxis.ofBlock(BigInteger.ONE.shiftLeft(200), 0), 64,
                LogicalAxis.ofBlock(BigInteger.ZERO, 0));
        assertThrows(IllegalArgumentException.class, () -> LogicalPositionAuthority.project(ZERO, tooFar));
        assertEquals(new PhysicalPosition(-29_999_999, 64, 0), initial.physical());
        assertEquals(ZERO, initial.frame());
    }

    // Half a sector: the far side of a rebase from the settled endpoint. Exact binary fractions keep the oracles independent of decimal rounding.
    private static final double HALF = FrameConstants.SECTOR_BLOCKS / 2;

    @Test void settledPlayerEndpointDoesNotReplaceExactMovementAuthority() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(HALF + .125, 64, -HALF - .125));
        var moved = initial.moveBy(ZERO, initial.physical(), .1, 64, -.1);
        double settledX = (HALF + .125) + .1, settledZ = (-HALF - .125) + -.1;
        assertEquals(new PhysicalPosition(settledX, 64, settledZ), moved.physical());
        assertNotEquals(ZERO.toLogical(moved.physical()), moved.logical());
        assertExact(new BigDecimal(HALF + .125).add(new BigDecimal(.1)), moved.logical().x());
        var preserved = LogicalPositionAuthority.restore(ZERO, moved.logical(), moved.physical(), moved.xLimit(), moved.zLimit());
        var shift = plan(ZERO, FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var target = preserved.rebase(shift, moved.physical());
        assertSame(moved.logical(), target.logical());
        // Independent oracle: retained exact authority minus one sector, rounded once to the nearest double.
        assertEquals(new PhysicalPosition(exact(moved.logical().x()).subtract(new BigDecimal(FrameConstants.SECTOR_BLOCKS)).doubleValue(), 64,
                exact(moved.logical().z()).add(new BigDecimal(FrameConstants.SECTOR_BLOCKS)).doubleValue()), target.physical());
        // Subtracting from the rounded endpoint would land on a different double: that is the bug this test guards.
        assertNotEquals(new PhysicalPosition(settledX - FrameConstants.SECTOR_BLOCKS, 64, settledZ + FrameConstants.SECTOR_BLOCKS), target.physical());
        assertNotEquals(target.physical(), NativePositionProjection.project(shift.after(), ZERO.toLogical(moved.physical())));
        var limited = preserved.withCollisionClamps(moved.logical().x(), NativePositionProjection.Limit.AT_LEAST_EXACT,
                moved.logical().z(), NativePositionProjection.Limit.AT_MOST_EXACT);
        assertEquals(limited.xLimit(), limited.rebase(shift, limited.physical()).xLimit());
        assertEquals(limited.zLimit(), limited.rebase(shift, limited.physical()).zLimit());
        assertNotEquals(target.physical(), limited.rebase(shift, limited.physical()).physical());
    }

    @Test void playerHistoryOffsetsRemainRelativeToTheRetainedMovementAuthority() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(HALF + .125, 64, -HALF - .125));
        var moved = initial.moveBy(ZERO, initial.physical(), .1, 64, -.1);
        var shift = plan(ZERO, FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var current = moved.rebase(shift, moved.physical());
        assertEquals(current.physical(), moved.move(ZERO, moved.physical(), moved.physical()).projectedTo(shift.after()).physical());
        var previous = new PhysicalPosition(HALF + .125, 65, -HALF - .125);
        var history = moved.move(ZERO, moved.physical(), previous);
        // Independent oracle: retained exact authority plus the exact native offset to the older endpoint.
        var expectedX = exact(moved.logical().x()).add(new BigDecimal(previous.x()).subtract(new BigDecimal(moved.physical().x())));
        assertExact(expectedX, history.logical().x());
        var expectedZ = exact(moved.logical().z()).add(new BigDecimal(previous.z()).subtract(new BigDecimal(moved.physical().z())));
        assertEquals(new PhysicalPosition(expectedX.subtract(new BigDecimal(FrameConstants.SECTOR_BLOCKS)).doubleValue(), 65,
                expectedZ.add(new BigDecimal(FrameConstants.SECTOR_BLOCKS)).doubleValue()), history.projectedTo(shift.after()).physical());
        assertNotEquals(current.physical(), history.projectedTo(shift.after()).physical());
        assertEquals(previous, history.physical());
        assertEquals(new PhysicalPosition((HALF + .125) + .1, 64, (-HALF - .125) + -.1), moved.physical());
    }

    private static RebasePlan plan(SimulationOrigin before, int dx, int dz) {
        return new RebasePlan(before, before.shifted(dx, dz), dx, dz);
    }

    private static BigDecimal exact(LogicalAxis axis) {
        return new BigDecimal(axis.absoluteBlock().toBigIntegerExact()).add(axis.fraction().toBigDecimalExact());
    }

    private static void assertExact(BigDecimal expected, LogicalAxis actual) {
        assertEquals(0, expected.compareTo(exact(actual)), () -> expected + " != " + actual.exactDisplay());
    }
}
