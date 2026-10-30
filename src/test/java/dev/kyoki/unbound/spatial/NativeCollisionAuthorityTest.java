package dev.kyoki.unbound.spatial;
import java.math.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NativeCollisionAuthorityTest {
    private static final SimulationOrigin ZERO=SimulationOrigin.zero(new SpaceId("minecraft:overworld"));
    @Test void addingClippedNativeDeltaAloneCanRetainResidualBeyondTheExactWall() {
        var before=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(.2,64,0)).projectedTo(ZERO.shifted(FrameConstants.SECTOR_BLOCKS,0));
        var wrong=before.moveBy(before.frame(),before.physical(),-before.physical().x(),64,0);
        assertTrue(wrong.physical().x()>0);
        var clamped=before.collisionMoved(before.frame(),before.physical(),-before.physical().x(),64,0,
                LogicalAxis.ofBlock(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS),0),NativePositionProjection.Limit.AT_MOST_EXACT,null,NativePositionProjection.Limit.NONE);
        assertEquals(0,clamped.physical().x());
        assertEquals(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS),clamped.logical().x().absoluteBlock().toBigIntegerExact());
        assertEquals(0,clamped.logical().x().fraction().toBigDecimalExact().signum());
    }
    @Test void exactPlaneClampReplacesOnlyClippedAxisAndRetainsUnclippedSubnormalDisplacement() {
        var before=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(.2,64,Double.MIN_VALUE)).projectedTo(ZERO.shifted(FrameConstants.SECTOR_BLOCKS,0));
        var plane=LogicalAxis.ofBlock(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS - 1),new BigDecimal(".875"));
        var moved=before.collisionMoved(before.frame(),before.physical(),FrameConstants.SECTOR_BLOCKS - 1 + .675,64,Double.MIN_VALUE,
                plane,NativePositionProjection.Limit.AT_MOST_EXACT,null,NativePositionProjection.Limit.NONE);
        assertSame(plane,moved.logical().x());assertEquals(-.125,moved.physical().x());
        assertEquals(0,new BigDecimal(Double.MIN_VALUE).multiply(BigDecimal.valueOf(2)).compareTo(moved.logical().z().fraction().toBigDecimalExact()));
        assertDoesNotThrow(moved::requireNativeBlockProjection);
    }
    @Test void positiveCollisionLimitRoundsInwardWhenClosestDoubleWouldBeBeyondPlane() {
        var before=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(0,64,0));
        var axis=LogicalAxis.ofBlock(BigInteger.ZERO,new BigDecimal(".2"));
        var result=before.withCollisionClamps(axis,NativePositionProjection.Limit.AT_MOST_EXACT,null,NativePositionProjection.Limit.NONE);
        assertEquals(Math.nextDown(.2),result.physical().x());
        assertTrue(new BigDecimal(result.physical().x()).compareTo(new BigDecimal(".2"))<=0);
        assertDoesNotThrow(result::requireNativeBlockProjection);
    }
    @Test void negativeCollisionLimitRoundsInwardAndCannotChangeLogicalVoxel() {
        var before=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(0,64,0));
        var axis=LogicalAxis.ofBlock(BigInteger.valueOf(-1),new BigDecimal(".8"));
        var result=before.withCollisionClamps(axis,NativePositionProjection.Limit.AT_LEAST_EXACT,null,NativePositionProjection.Limit.NONE);
        assertEquals(Math.nextUp(-.2),result.physical().x());
        assertTrue(new BigDecimal(result.physical().x()).compareTo(new BigDecimal("-.2"))>=0);
        assertDoesNotThrow(result::requireNativeBlockProjection);
    }
    @Test void inverseRebasesPreserveExactCollisionPlaneAndItsInwardProjectionRule() {
        var before=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(0,64,0)).withCollisionClamps(
                LogicalAxis.ofBlock(BigInteger.ZERO,new BigDecimal(".2")),NativePositionProjection.Limit.AT_MOST_EXACT,null,NativePositionProjection.Limit.NONE);
        var moved=before;
        for(int i=0;i<128;i++)moved=moved.projectedTo(ZERO.shifted(FrameConstants.SECTOR_BLOCKS,0)).projectedTo(ZERO);
        assertEquals(before,moved);assertSame(before.logical(),moved.logical());
    }
    @Test void NativeYOnlyPlacementPreservesUntouchedExactResidualButAbsoluteDestinationAdoptsItsValue() {
        var initial=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(Double.MIN_VALUE,64,0)).projectedTo(ZERO.shifted(FrameConstants.SECTOR_BLOCKS,0));
        var residual=initial.move(initial.frame(),initial.physical(),new PhysicalPosition(0,64,0));
        var yOnly=residual.placedPhysical(residual.frame(),residual.physical(),new PhysicalPosition(0,65,0));
        assertSame(residual.logical().x(),yOnly.logical().x());assertEquals(0,yOnly.physical().x());
        var placed=yOnly.positionedAt(yOnly.frame(),yOnly.physical(),yOnly.frame().toLogical(yOnly.physical()));
        assertNotEquals(yOnly.logical().x(),placed.logical().x());
    }
    @Test void OnePrePacketBaselineAvoidsApplyingAcceptedMovementTwice() {
        var before=LogicalPositionAuthority.bind(ZERO,new PhysicalPosition(Double.MIN_VALUE,64,0)).projectedTo(ZERO.shifted(FrameConstants.SECTOR_BLOCKS,0));
        var accepted=before.moveBy(before.frame(),before.physical(),FrameConstants.SECTOR_BLOCKS,64,0);
        var reconciled=before.moveToEndpoint(before.frame(),before.physical(),new PhysicalPosition(0,64,0));
        assertEquals(accepted,reconciled);
        assertEquals(new BigDecimal(FrameConstants.SECTOR_BLOCKS).add(new BigDecimal(Double.MIN_VALUE)),new BigDecimal(reconciled.logical().x().absoluteBlock().toBigIntegerExact()).add(reconciled.logical().x().fraction().toBigDecimalExact()));
    }
}
