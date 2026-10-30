package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativePositionProjectionTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final SimulationOrigin ZERO = SimulationOrigin.zero(SPACE);

    @Test void integerFaceRoundingPreservesBothSignedSubnormalVoxelsAfterRebase() {
        for (double value : new double[]{Double.MIN_VALUE, -Double.MIN_VALUE, .1, -.1}) {
            var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(value, 64, -value));
            for (int shift : new int[]{-FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS}) {
                var frame = ZERO.shifted(shift, -shift);
                var projected = LogicalPositionAuthority.project(frame, initial.logical());
                assertSame(initial.logical(), projected.logical());
                assertDoesNotThrow(projected::requireNativeBlockProjection);
                assertEquals(initial.physical(), LogicalPositionAuthority.project(ZERO, projected.logical()).physical());
            }
        }
    }

    @Test void decimalFractionsRoundingToIntegerOrZeroRemainWithinTheirDeclaredVoxel() {
        BigDecimal fraction = BigDecimal.ONE.subtract(BigDecimal.ONE.scaleByPowerOfTen(-2000));
        var logical = new LogicalPosition(SPACE, LogicalAxis.ofBlock(BigInteger.ZERO, fraction), 64,
                LogicalAxis.ofBlock(BigInteger.valueOf(-1), fraction));
        var physical = NativePositionProjection.project(ZERO, logical);
        assertEquals(Math.nextDown(1.0), physical.x());
        assertEquals(-Double.MIN_VALUE, physical.z());
        assertDoesNotThrow(LogicalPositionAuthority.project(ZERO, logical)::requireNativeBlockProjection);
    }

    @Test void roundingAtStrictVanillaEnvelopeKeepsValidInteriorVoxelsAndRejectsExactExterior() {
        BigDecimal tiny = BigDecimal.ONE.scaleByPowerOfTen(-100);
        var logical = new LogicalPosition(SPACE, LogicalAxis.ofBlock(BigInteger.valueOf(-30_000_000), tiny), 64,
                LogicalAxis.ofBlock(BigInteger.valueOf(29_999_999), BigDecimal.ONE.subtract(tiny)));
        var physical = NativePositionProjection.project(ZERO, logical);
        assertEquals(Math.nextUp(-30_000_000.0), physical.x());
        assertEquals(Math.nextDown(30_000_000.0), physical.z());
        assertDoesNotThrow(LogicalPositionAuthority.project(ZERO, logical)::requireNativeBlockProjection);
        var exterior = new LogicalPosition(SPACE, LogicalAxis.ofBlock(BigInteger.valueOf(-30_000_000), 0), 64, logical.z());
        assertThrows(IllegalArgumentException.class, () -> NativePositionProjection.project(ZERO, exterior));
    }

    @Test void remoteArbitraryPrecisionFramesAndPrecisionEdgesRetainNativeBlockIdentity() {
        var huge = BigInteger.ONE.shiftLeft(512);
        var frame = new SimulationOrigin(SPACE, huge, huge.negate());
        for (int precision : new int[]{17, 50, 1074, 2000}) {
            BigDecimal fraction = BigDecimal.ONE.subtract(BigDecimal.ONE.scaleByPowerOfTen(-precision));
            for (int localBlock : new int[]{-FrameConstants.SECTOR_BLOCKS - 1, -FrameConstants.SECTOR_BLOCKS, -1, 0, FrameConstants.SECTOR_BLOCKS - 1, FrameConstants.SECTOR_BLOCKS}) {
                var logical = new LogicalPosition(SPACE,
                        LogicalAxis.ofBlock(huge.multiply(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS)).add(BigInteger.valueOf(localBlock)), fraction), 64,
                        LogicalAxis.ofBlock(huge.negate().multiply(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS)).add(BigInteger.valueOf(-localBlock)), fraction));
                var projected = LogicalPositionAuthority.project(frame, logical);
                assertEquals(localBlock, (int)Math.floor(projected.physical().x()));
                assertEquals(-localBlock, (int)Math.floor(projected.physical().z()));
                assertDoesNotThrow(projected::requireNativeBlockProjection);
                assertSame(logical, projected.logical());
            }
        }
    }

    @Test void explicitAcceptedDisplacementIsRetainedWhenNativeEndpointAdditionRoundsToNoOp() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(.1, 64, -.1));
        assertEquals(initial.physical().x(), initial.physical().x() + Double.MIN_VALUE);
        var moved = initial.moveBy(ZERO, initial.physical(), Double.MIN_VALUE, 64, -Double.MIN_VALUE);
        assertExact(new BigDecimal(.1).add(new BigDecimal(Double.MIN_VALUE)), moved.logical().x());
        assertExact(new BigDecimal(-.1).subtract(new BigDecimal(Double.MIN_VALUE)), moved.logical().z());
        assertEquals(initial.physical(), moved.physical());
        assertNotEquals(initial.logical(), moved.logical());
        assertDoesNotThrow(moved::requireNativeBlockProjection);
    }

    @Test void canonicalProjectionAfterEachExplicitMovementKeepsLogicalAndNativeVoxelTogether() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(Double.MIN_VALUE, 64, 0));
        var shifted = initial.rebase(new RebasePlan(ZERO, ZERO.shifted(FrameConstants.SECTOR_BLOCKS, 0), FrameConstants.SECTOR_BLOCKS, 0), initial.physical());
        var moved = shifted.moveBy(shifted.frame(), shifted.physical(), FrameConstants.SECTOR_BLOCKS, 64, 0);
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS).add(new BigDecimal(Double.MIN_VALUE)), moved.logical().x());
        assertEquals(Double.MIN_VALUE, moved.physical().x());
        moved = moved.moveBy(moved.frame(), moved.physical(), -Double.MIN_VALUE, 64, 0);
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS), moved.logical().x());
        assertEquals(0, moved.physical().x());
        assertDoesNotThrow(moved::requireNativeBlockProjection);
        moved = moved.moveBy(moved.frame(), moved.physical(), -Double.MIN_VALUE, 64, 0);
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS).subtract(new BigDecimal(Double.MIN_VALUE)), moved.logical().x());
        assertEquals(-Double.MIN_VALUE, moved.physical().x());
        assertDoesNotThrow(moved::requireNativeBlockProjection);
    }

    @Test void absolutePlacementAdoptsItsDestinationWhileMovementAndRebaseRetainTheirAuthority() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(Double.MIN_VALUE, 64, 0));
        var shifted = initial.rebase(new RebasePlan(ZERO, ZERO.shifted(FrameConstants.SECTOR_BLOCKS, 0), FrameConstants.SECTOR_BLOCKS, 0), initial.physical());
        var moved = shifted.moveBy(shifted.frame(), shifted.physical(), FrameConstants.SECTOR_BLOCKS, 64, 0);
        var destination = moved.frame().toLogical(new PhysicalPosition(0, 64, 0));
        var placed = moved.positionedAt(moved.frame(), moved.physical(), destination);
        assertSame(destination, placed.logical());
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS), placed.logical().x());
        assertNotEquals(moved.logical(), placed.logical());
        assertEquals(new PhysicalPosition(0, 64, 0), placed.physical());
    }

    @Test void validatedMovementEndpointProjectsWithinTheExactDestinationVoxel() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(Double.MIN_VALUE, 64, 0));
        var shifted = initial.rebase(new RebasePlan(ZERO, ZERO.shifted(FrameConstants.SECTOR_BLOCKS, 0), FrameConstants.SECTOR_BLOCKS, 0), initial.physical());
        var legacy = shifted.move(shifted.frame(), shifted.physical(), new PhysicalPosition(0, 64, 0));
        var requested = new PhysicalPosition(-Double.MIN_VALUE, 64, 0);
        var planned = legacy.moveToEndpoint(legacy.frame(), legacy.physical(), requested);
        assertExact(new BigDecimal(FrameConstants.SECTOR_BLOCKS), planned.logical().x());
        assertNotEquals(requested, planned.physical());
        assertEquals(0, planned.physical().x());
        assertDoesNotThrow(planned::requireNativeBlockProjection);
    }

    @Test void invalidExplicitIntentRefusesBeforeProducingAnySuccessor() {
        var initial = LogicalPositionAuthority.bind(ZERO, new PhysicalPosition(.1, 64, -.1));
        assertThrows(IllegalArgumentException.class, () -> initial.moveBy(ZERO, initial.physical(), Double.NaN, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> initial.moveBy(ZERO, initial.physical(), 30_000_001, 64, 0));
        assertEquals(new PhysicalPosition(.1, 64, -.1), initial.physical());
    }

    private static void assertExact(BigDecimal expected, LogicalAxis actual) {
        assertEquals(0, expected.compareTo(new BigDecimal(actual.absoluteBlock().toBigIntegerExact()).add(actual.fraction().toBigDecimalExact())));
    }
}
