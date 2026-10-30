package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpatialModelTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final SimulationOrigin ZERO = SimulationOrigin.zero(SPACE);

    @Test void negativeBoundariesUseFloorDivision() {
        long[] blocks = {-FrameConstants.SECTOR_BLOCKS - 1, -FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS + 1, -1, 0, 1, FrameConstants.SECTOR_BLOCKS - 1, FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS + 1};
        for (long block : blocks) {
            LogicalAxis axis = LogicalAxis.ofBlock(BigInteger.valueOf(block), .25);
            assertEquals(Math.floorDiv(block, FrameConstants.SECTOR_BLOCKS), axis.sector().toBigIntegerExact().longValueExact());
            assertEquals(Math.floorMod(block, FrameConstants.SECTOR_BLOCKS), axis.block());
            assertEquals(BigInteger.valueOf(block), axis.absoluteBlock().toBigIntegerExact());
        }
    }
    @Test void arbitraryPrecisionBlocksDoNotCollapseToLongOrDouble() {
        BigInteger base = BigInteger.TEN.pow(100);
        for (BigInteger sign : new BigInteger[]{BigInteger.ONE, BigInteger.ONE.negate()}) {
            BigInteger block = base.multiply(sign).add(BigInteger.valueOf(8191));
            LogicalAxis axis = LogicalAxis.ofBlock(block, .75);
            assertEquals(block, axis.absoluteBlock().toBigIntegerExact());
            assertEquals(block.add(BigInteger.ONE), axis.addBlocks(BigInteger.ONE).absoluteBlock().toBigIntegerExact());
        }
    }
    @Test void randomizedLocalRoundTripsAtEnormousOrigins() {
        Random random = new Random(0x554e424f554e44L);
        for (int i = 0; i < 5000; i++) {
            BigInteger sx = new BigInteger(512, random).subtract(BigInteger.ONE.shiftLeft(511));
            BigInteger sz = new BigInteger(512, random).subtract(BigInteger.ONE.shiftLeft(511));
            SimulationOrigin origin = new SimulationOrigin(SPACE, sx, sz);
            PhysicalPosition physical = new PhysicalPosition(random.nextInt(50000) - 25000 + random.nextInt(1024) / 1024.0,
                    random.nextInt(300) - 64, random.nextInt(50000) - 25000 + random.nextInt(1024) / 1024.0);
            assertEquals(physical, origin.toPhysical(origin.toLogical(physical)));
        }
    }
    @Test void samePhysicalPositionHasDifferentBlockIdentityAcrossOriginsAndSpaces() {
        var shifted = ZERO.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        assertNotEquals(ZERO.blockKey(0, 64, 0), shifted.blockKey(0, 64, 0));
        assertEquals(ZERO.blockKey(FrameConstants.REBASE_THRESHOLD_BLOCKS, 64, -FrameConstants.REBASE_THRESHOLD_BLOCKS), shifted.blockKey(FrameConstants.REBASE_THRESHOLD_BLOCKS - FrameConstants.SECTOR_BLOCKS, 64, FrameConstants.SECTOR_BLOCKS - FrameConstants.REBASE_THRESHOLD_BLOCKS));
        var modded = SimulationOrigin.zero(new SpaceId("example:orbital/moon"));
        assertNotEquals(ZERO.blockKey(0, 64, 0), modded.blockKey(0, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> modded.toPhysical(ZERO.toLogical(new PhysicalPosition(0, 64, 0))));
    }
    @Test void unalignedOriginShiftsAndInconsistentPlansAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ZERO.shifted(16, 0));
        assertThrows(IllegalArgumentException.class, () -> new RebasePlan(ZERO, ZERO, FrameConstants.SECTOR_BLOCKS, 0));
        assertThrows(IllegalArgumentException.class, () -> new RebasePlan(ZERO, ZERO, 0, 0));
    }
    @Test void thresholdEqualityBothSignsAndAxesRecenterWithoutOscillation() {
        RebasePolicy policy = new RebasePolicy(FrameConstants.REBASE_THRESHOLD_BLOCKS);
        for (int sign : new int[]{-1, 1}) {
            for (boolean xAxis : new boolean[]{false, true}) {
                var inside = new PhysicalPosition(xAxis ? sign * 6143.99 : 0, 64, xAxis ? 0 : sign * 6143.99);
                assertTrue(policy.plan(ZERO, inside).isEmpty());
                var edge = new PhysicalPosition(xAxis ? sign * FrameConstants.REBASE_THRESHOLD_BLOCKS : 0, 64, xAxis ? 0 : sign * FrameConstants.REBASE_THRESHOLD_BLOCKS);
                RebasePlan plan = policy.plan(ZERO, edge).orElseThrow();
                var projection = plan.project(edge);
                assertEquals(ZERO.toLogical(edge), projection.logical());
                assertEquals(projection.logical(), plan.after().toLogical(projection.physical()));
                assertTrue(policy.plan(plan.after(), projection.physical()).isEmpty());
            }
        }
    }
    @Test void simultaneousAxesExtremeVelocityAndHugeOrigins() {
        var origin = new SimulationOrigin(SPACE, BigInteger.TEN.pow(30), BigInteger.TEN.pow(30).negate());
        var physical = new PhysicalPosition(2_000_000.25, 70, -3_000_000.75);
        var plan = new RebasePolicy(FrameConstants.REBASE_THRESHOLD_BLOCKS).plan(origin, physical).orElseThrow();
        assertEquals(origin.toLogical(physical), plan.project(physical).logical());
        assertEquals(plan.project(physical).logical(), plan.after().toLogical(plan.project(physical).physical()));
        assertTrue(Math.abs(plan.project(physical).physical().x()) <= FrameConstants.SECTOR_BLOCKS / 2);
        assertTrue(Math.abs(plan.project(physical).physical().z()) <= FrameConstants.SECTOR_BLOCKS / 2);
    }
    @Test void projectionsRetainFractionalAuthorityWhenDoubleSubtractionRounds() {
        var physical = new PhysicalPosition(.1, 64, FrameConstants.SECTOR_BLOCKS + .1);
        var plan = new RebasePlan(ZERO, ZERO.shifted(FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS), FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS);
        var projection = plan.project(physical);
        assertEquals(ZERO.toLogical(physical), projection.logical());
        assertNotEquals(projection.logical().x().fraction().toBigDecimalExact(), plan.after().toLogical(projection.physical()).x().fraction().toBigDecimalExact());
    }
    @Test void physicalWindowRejectsDistantLogicalPositionsBeforeNarrowing() {
        var far = new LogicalPosition(SPACE, LogicalAxis.ofBlock(BigInteger.TEN.pow(30), 0), 64,
                LogicalAxis.ofBlock(BigInteger.ZERO, 0));
        assertThrows(IllegalArgumentException.class, () -> ZERO.toPhysical(far));
        assertThrows(IllegalArgumentException.class, () -> new PhysicalPosition(30_000_000, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> new PhysicalPosition(Double.NaN, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> new PhysicalPosition(0, Double.POSITIVE_INFINITY, 0));
    }
    @Test void rejectsNoncanonicalAxisAndConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new LogicalAxis(BigInteger.ZERO, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new LogicalAxis(BigInteger.ZERO, FrameConstants.SECTOR_BLOCKS, 0));
        assertThrows(IllegalArgumentException.class, () -> new LogicalAxis(BigInteger.ZERO, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new LogicalAxis(BigInteger.ZERO, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new RebasePolicy(FrameConstants.SECTOR_BLOCKS / 2));
        assertThrows(IllegalArgumentException.class, () -> new RebasePolicy(FrameConstants.SECTOR_BLOCKS + 1));
        assertThrows(IllegalArgumentException.class, () -> new SpaceId("Not a space"));
    }
    @Test void fractionsNearNegativeZeroAndSafeEnvelopeRoundTripExactly() {
        for (double x : new double[]{-Double.MIN_VALUE, -1e-100, Math.nextDown(0.0), Math.nextUp(-30_000_000.0), .1, -.1}) {
            PhysicalPosition physical = new PhysicalPosition(x, 64, x);
            assertEquals(physical, ZERO.toPhysical(ZERO.toLogical(physical)));
        }
    }
    @Test void negativeZeroIsCanonical() {
        var physical = new PhysicalPosition(-0.0, -0.0, -0.0);
        assertEquals(new PhysicalPosition(0, 0, 0), physical);
        assertEquals(physical, ZERO.toPhysical(ZERO.toLogical(physical)));
        assertEquals(new LogicalAxis(BigInteger.ZERO, 0, 0), new LogicalAxis(BigInteger.ZERO, 0, -0.0));
    }
}
