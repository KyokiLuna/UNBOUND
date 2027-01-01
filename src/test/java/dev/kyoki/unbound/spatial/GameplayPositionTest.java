package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GameplayPositionTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void pastedQuarterStepsCrossSignedRegionAndSlabWidthsInBothDirections() {
        var space = new SpaceId("test:signed_owners");
        var zero = GameplayPosition.blocks(space, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO);
        for (int bits : new int[]{7, 15, 23, 31}) for (int sign : new int[]{-1, 1}) {
            var edge = BigInteger.valueOf(sign).shiftLeft(bits);
            var horizontal = edge.shiftLeft(9);
            var vertical = edge.shiftLeft(11);
            var tiny = ExactDecimal.parse("1e-" + edge.abs());
            var start = new GameplayPosition(space, LogicalAxis.ofBlock(horizontal.subtract(BigInteger.ONE), tiny),
                    LogicalVerticalAxis.ofBlock(vertical.subtract(BigInteger.ONE), tiny),
                    LogicalAxis.ofBlock(horizontal.add(BigInteger.ONE), tiny));
            var point = start;
            var previous = new PhysicalPosition(-1, -1, 1);
            for (int i = 0; i <= 16; i++) {
                int q = 4 - Math.abs(8 - i);
                var next = new PhysicalPosition(q * .25, q * .25, -q * .25);
                var moved = point.movedByNativeDisplacement(previous, next);
                previous = next;
                point = CoordinateText.paste(CoordinateText.command(moved), zero, -1);
                var x = horizontal.add(BigInteger.valueOf(Math.floorDiv(q, 4)));
                var y = vertical.add(BigInteger.valueOf(Math.floorDiv(q, 4)));
                var z = horizontal.add(BigInteger.valueOf(Math.floorDiv(-q, 4)));
                assertEquals(x, point.x().absoluteBlock().toBigIntegerExact());
                assertEquals(y, point.y().absoluteBlock().toBigIntegerExact());
                assertEquals(z, point.z().absoluteBlock().toBigIntegerExact());
                var positive = ExactDecimal.of(Math.floorMod(q, 4)).divideSmall(4);
                assertEquals(positive, point.x().fraction().subtract(tiny));
                assertEquals(positive, point.y().fraction().subtract(tiny));
                assertEquals(ExactDecimal.of(Math.floorMod(-q, 4)).divideSmall(4), point.z().fraction().subtract(tiny));
                var region = LogicalSectionKey.containing(point).column().inStorageSlab(point.y().sector()).regionAddress();
                assertEquals(new LogicalRegionKey(space, ExactInteger.of(x.shiftRight(9)), ExactInteger.of(z.shiftRight(9)),
                        ExactInteger.of(y.shiftRight(11))), region.region());
                assertEquals(x.shiftRight(4).mod(BigInteger.valueOf(32)).intValueExact(), region.localX());
                assertEquals(z.shiftRight(4).mod(BigInteger.valueOf(32)).intValueExact(), region.localZ());
            }
            assertEquals(start, point);
        }
    }

    @Test void localMovementSharesStationaryAxesAndCopiesExactResiduals() {
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var forward = new PhysicalPosition(0.25, 0, -0.0);
        var backward = new PhysicalPosition(-0.25, -0.0, 0);
        var zero = new PhysicalPosition(0, 0, 0);
        boolean shared = true;
        for (String expression : new String[]{"2^63", "-2^4096", "10^4120", "-10^(10^100)"}) {
            var n = ExactInteger.parse(expression);
            var origin = new GameplayPosition(SPACE,
                    LogicalAxis.ofBlock(n.subtract(ExactInteger.ONE), ExactDecimal.parse("0.75")),
                    LogicalVerticalAxis.ofBlock(n.negate(), ExactDecimal.ONE.divideSmall(3)),
                    LogicalAxis.ofBlock(n, ExactDecimal.parse("1e-1000000")));
            var moved = origin.offset(forward);
            assertEquals(n, moved.x().absoluteBlock());
            assertEquals(ExactDecimal.ZERO, moved.x().fraction());
            assertEquals(origin, moved.movedByNativeDisplacement(forward, zero));
            assertEquals(moved, CoordinateText.paste(CoordinateText.command(moved), origin, -1));
            var restored = GameplayPosition.blocks(SPACE, ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ZERO);
            for (int axis = 0; axis < 3; axis++)
                restored = CoordinateText.paste(CoordinateText.quotedAxis(moved, axis), restored, axis);
            assertEquals(moved, restored);
            var current = origin;
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < 256; i++) {
                current = current.offset(forward);
                shared &= origin.y() == current.y() && origin.z() == current.z();
                current = current.offset(backward);
            }
            long nanos = System.nanoTime() - start;
            long bytes = bean.getCurrentThreadAllocatedBytes() - allocated;
            System.out.println("UNBOUND_LOCAL_MOTION " + expression + " steps=512 bytes=" + bytes + " nanos=" + nanos);
            assertEquals(origin, current);
        }
        assertTrue(shared, "stationary sparse and rational axes rebuilt during local travel");
    }

    @Test void allThreeAxesRemainExactThroughTenToTheHundred() {
        for (int power : new int[]{0,12,30,100}) for (int sign : new int[]{-1,1}) {
            BigInteger n = BigInteger.TEN.pow(power).multiply(BigInteger.valueOf(sign));
            GameplayPosition p = GameplayPosition.blocks(SPACE, n.subtract(BigInteger.ONE), n, n.add(BigInteger.ONE));
            var physical = p.project(p.centeredSectorX(),p.centeredSectorY(),p.centeredSectorZ());
            assertEquals(p, GameplayPosition.capture(SPACE,p.centeredSectorX(),p.centeredSectorY(),p.centeredSectorZ(),physical.x(),physical.y(),physical.z()));
            assertTrue(Math.abs(physical.x()) <= LogicalAxis.SECTOR_BLOCKS/2);
            assertTrue(Math.abs(physical.y()) <= LogicalVerticalAxis.SECTOR_BLOCKS/2);
        }
    }

    @Test void negativeFractionSurvivesFrameCapture() {
        BigInteger n = BigInteger.TEN.pow(100).negate();
        var p = GameplayPosition.capture(SPACE,n,n,n,-1.25,-17.5,0.125);
        assertEquals(new BigDecimal("0.75"),p.x().fraction().toBigDecimalExact());
        assertEquals(new BigDecimal("0.5"),p.y().fraction().toBigDecimalExact());
        assertEquals(new PhysicalPosition(-1.25,-17.5,0.125),p.project(n,n,n));
        assertThrows(IllegalArgumentException.class,()->p.project(BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO));
    }

    @Test void hudOriginDisplacementRetainsPagesAndEveryFractionAtSymbolicCoordinates() {
        var huge = ExactInteger.parse("2^(10^100)");
        for (int sign : new int[]{-1, 1}) {
            var sector = huge.multiply(ExactInteger.of(sign));
            var vertical = new VerticalOrigin(sector, 7);
            var origin = GameplayPosition.capture(SPACE, sector, vertical, sector, 0.25, 0.5, 0.75);
            var local = new PhysicalPosition(-1.5, -256.75, 2.5);
            var actual = origin.offset(local);
            assertEquals(GameplayPosition.capture(SPACE, sector, vertical, sector, -1.25, -256.25, 3.25), actual);
        }
    }

    @Test void portalProjectionRetainsSubUlpResidualThroughOrdinaryMovement() {
        var nether = new SpaceId("unbound:the_nether");
        var sector = ExactInteger.ONE;
        var zero = ExactInteger.ZERO;
        var vertical = VerticalOrigin.zero();
        double sourceX = Math.nextUp(4.0);
        var source = GameplayPosition.capture(SPACE, sector, vertical, sector.negate(), sourceX, 70.25, -sourceX);
        var target = PortalScaling.toNether(source, nether);
        var epsilon = ExactDecimal.of(0x1p-53);

        assertEquals(ExactInteger.of(16384), target.x().absoluteBlock());
        assertEquals(ExactDecimal.parse("0.5").add(epsilon), target.x().fraction());
        assertEquals(ExactInteger.of(-16385), target.z().absoluteBlock());
        assertEquals(ExactDecimal.parse("0.5").subtract(epsilon), target.z().fraction());

        var installed = target.project(zero, vertical, zero);
        assertEquals(new PhysicalPosition(16384.5, 70.25, -16384.5), installed);
        assertNotEquals(target, GameplayPosition.capture(nether, zero, vertical, zero,
                installed.x(), installed.y(), installed.z()));
        assertSame(target, target.movedByNativeDisplacement(installed, installed));
        assertEquals(source, PortalScaling.toOverworld(target, SPACE));

        var nativeStep = new PhysicalPosition(16384.75, 70, -16384.75);
        var moved = target.movedByNativeDisplacement(installed, nativeStep);
        assertEquals(ExactDecimal.parse("0.75").add(epsilon), moved.x().fraction());
        assertEquals(ExactDecimal.parse("0.25").subtract(epsilon), moved.z().fraction());
        var expectedSource = GameplayPosition.capture(SPACE, sector, vertical, sector.negate(),
                Math.nextUp(6.0), 70, -Math.nextUp(6.0));
        assertEquals(expectedSource, PortalScaling.toOverworld(moved, SPACE));
        assertEquals(target, moved.movedByNativeDisplacement(nativeStep, installed));
    }

    @Test void nativeEndpointDifferenceDoesNotRoundBeforeApplyingMovement() {
        var zero = ExactInteger.ZERO;
        var vertical = VerticalOrigin.zero();
        var before = new PhysicalPosition(0x1p-54, -0x1p-54, 0.0);
        var after = new PhysicalPosition(1, -1, -0.0);
        assertEquals(1.0, after.x() - before.x());
        assertEquals(-1.0, after.y() - before.y());

        var initial = GameplayPosition.capture(SPACE, zero, vertical, zero, before.x(), before.y(), before.z());
        var expected = GameplayPosition.capture(SPACE, zero, vertical, zero, after.x(), after.y(), after.z());
        assertEquals(expected, initial.movedByNativeDisplacement(before, after));
        assertEquals(initial, expected.movedByNativeDisplacement(after, before));
    }

    @Test void signedNativeMotionCarriesAcrossSectorsAndAllowsFrameReprojection() {
        var remote = ExactInteger.parse("2^(10^100)");
        var vertical = new VerticalOrigin(remote.negate(), 7);
        var epsilon = ExactDecimal.of(0x1p-80);
        var delta = ExactDecimal.parse("0.25");
        double zEdge = LogicalAxis.SECTOR_BLOCKS;
        var before = new PhysicalPosition(-0.25, 255.75, zEdge - 0.25);
        var observed = GameplayPosition.capture(SPACE, remote, vertical, remote.negate(),
                before.x(), before.y(), before.z());
        var initial = new GameplayPosition(SPACE,
                new LogicalAxis(observed.x().sector(), observed.x().block(), observed.x().fraction().add(epsilon)),
                new LogicalVerticalAxis(observed.y().sector(), observed.y().block(), observed.y().fraction().subtract(epsilon)),
                new LogicalAxis(observed.z().sector(), observed.z().block(), observed.z().fraction().add(epsilon)));
        assertEquals(before, initial.project(remote, vertical, remote.negate()));

        var moved = initial.movedByNativeDisplacement(before, new PhysicalPosition(0.25, 256.25, zEdge + 0.25));
        assertEquals(new LogicalAxis(remote, 0, delta.add(epsilon)), moved.x());
        assertEquals(new LogicalVerticalAxis(remote.negate().add(ExactInteger.ONE), 0, delta.subtract(epsilon)), moved.y());
        assertEquals(new LogicalAxis(remote.negate().add(ExactInteger.ONE), 0, delta.add(epsilon)), moved.z());

        var shiftedVertical = vertical.shiftedPages(1);
        var shiftedZ = remote.negate().add(ExactInteger.ONE);
        var rebound = moved.project(remote, shiftedVertical, shiftedZ);
        assertEquals(new PhysicalPosition(0.25, 0.25, 0.25), rebound);
        var reverse = new PhysicalPosition(-0.25, -0.25, -0.25);
        assertEquals(initial, moved.movedByNativeDisplacement(rebound, reverse));
        assertEquals(reverse, initial.project(remote, shiftedVertical, shiftedZ));
    }

    @Test void observedVoxelEdgeKeepsExactCarryAndCheckedProjection() {
        var zero = ExactInteger.ZERO;
        var vertical = VerticalOrigin.zero();
        var epsilon = ExactDecimal.of(0x1p-80);
        var almostHalf = ExactDecimal.parse("0.5").subtract(epsilon);
        var initial = new GameplayPosition(SPACE, new LogicalAxis(zero, 1, almostHalf),
                new LogicalVerticalAxis(zero, 1, almostHalf), new LogicalAxis(zero, 1, almostHalf));
        var installed = initial.project(zero, vertical, zero);
        assertEquals(new PhysicalPosition(1.5, 1.5, 1.5), installed);

        var observation = new PhysicalPosition(2, 2, 2);
        var moved = initial.movedByNativeDisplacement(installed, observation);
        var beforeVoxelEdge = ExactDecimal.ONE.subtract(epsilon);
        assertEquals(new LogicalAxis(zero, 1, beforeVoxelEdge), moved.x());
        assertEquals(new LogicalVerticalAxis(zero, 1, beforeVoxelEdge), moved.y());
        assertEquals(new LogicalAxis(zero, 1, beforeVoxelEdge), moved.z());
        var edgeProjection = Math.nextDown(2.0);
        assertEquals(new PhysicalPosition(edgeProjection, edgeProjection, edgeProjection),
                moved.project(zero, vertical, zero));
    }

    @Test void arrivingAtAnySignedLogicalHeightSelectsOneCenteredPageWithoutChangingAxisUnits() {
        var huge = ExactInteger.parse("2^(10^100)");
        for (var base : new ExactInteger[]{ExactInteger.ZERO, huge, huge.negate()}) {
            for (int offset : new int[]{-1025, -769, -256, -128, -1, 0, 127, 128, 255, 767, 1023}) {
                var position = GameplayPosition.blocks(SPACE, ExactInteger.ZERO, base.add(ExactInteger.of(offset)), ExactInteger.ZERO);
                var vertical = position.centeredVerticalPage();
                double local = vertical.toPhysical(position.y());
                assertTrue(local >= -128 && local < 128);
                assertEquals(position.y(), vertical.toLogical(local));
                assertEquals(2048, LogicalVerticalAxis.SECTOR_BLOCKS);
            }
        }
    }
}
