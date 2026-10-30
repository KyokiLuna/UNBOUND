package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GenerationChunkGeometryTest {
    private static final SpaceId TERRAIN = new SpaceId("unbound:overworld");

    @Test void canonicalChunkIdentitySurvivesAFrameShiftAtTenToTheHundred() {
        BigInteger huge = BigInteger.TEN.pow(100);
        var frame = new SimulationOrigin(new SpaceId("unbound:test/yslab1"), huge, huge.negate());
        var first = GenerationChunkGeometry.logical(frame, TERRAIN, 17, -29);
        var moved = frame.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        assertEquals(first, GenerationChunkGeometry.logical(moved, TERRAIN, 17 - FrameConstants.SECTOR_CHUNKS, -29 + FrameConstants.SECTOR_CHUNKS));
        assertEquals(new PhysicalChunkPosition(17, -29), GenerationChunkGeometry.physical(frame, TERRAIN, first));
        assertEquals(TERRAIN, first.space());
    }

    @Test void squareSelectionIsExactAtHugeMagnitudeAndHasAnInclusiveMargin() {
        var huge = new LogicalChunkKey(TERRAIN, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var edge = new LogicalChunkKey(TERRAIN, huge.x().add(BigInteger.valueOf(20)), huge.z().subtract(BigInteger.valueOf(20)));
        assertTrue(GenerationChunkGeometry.withinSquare(edge, huge, 12, 8));
        assertFalse(GenerationChunkGeometry.withinSquare(edge, huge, 12, 7));
        assertFalse(GenerationChunkGeometry.withinSquare(GenerationChunkGeometry.atOrigin(TERRAIN, 0, 0), huge, Integer.MAX_VALUE, 8));
        var max = GenerationChunkGeometry.atOrigin(TERRAIN, Integer.MAX_VALUE, 0);
        assertTrue(GenerationChunkGeometry.withinSquare(max, GenerationChunkGeometry.atOrigin(TERRAIN, -8, 0), Integer.MAX_VALUE, 8));
    }

    @Test void projectionRejectsCrossDimensionAndOutOfFrameCandidates() {
        var frame = SimulationOrigin.zero(TERRAIN);
        var other = new SpaceId("unbound:other");
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkGeometry.physical(frame, TERRAIN, GenerationChunkGeometry.atOrigin(other, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkGeometry.withinSquare(GenerationChunkGeometry.atOrigin(other, 0, 0), GenerationChunkGeometry.atOrigin(TERRAIN, 0, 0), 1, 0));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkGeometry.physical(frame, TERRAIN, new LogicalChunkKey(TERRAIN, BigInteger.TEN.pow(100), BigInteger.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkGeometry.withinSquare(GenerationChunkGeometry.atOrigin(TERRAIN, 0, 0), GenerationChunkGeometry.atOrigin(TERRAIN, 0, 0), -1, 8));
    }

    @Test void candidateChartUsesExactFloorCellsAndPreservesTheStorageAlias() {
        var alias = new SpaceId("unbound:test/yslab1");
        var frame = SimulationOrigin.zero(alias);
        var candidate = new LogicalChunkKey(TERRAIN, BigInteger.TEN.pow(100).negate().subtract(BigInteger.ONE), BigInteger.TEN.pow(100));
        var chart = GenerationChunkGeometry.chart(frame, TERRAIN, candidate);
        assertEquals(alias, chart.origin().space());
        assertTrue(chart.candidate().x() >= 0 && chart.candidate().x() < FrameConstants.SECTOR_CHUNKS);
        assertTrue(chart.candidate().z() >= 0 && chart.candidate().z() < FrameConstants.SECTOR_CHUNKS);
        assertEquals(candidate, GenerationChunkGeometry.logical(chart.origin(), TERRAIN, chart.candidate().x(), chart.candidate().z()));
        assertEquals(chart, GenerationChunkGeometry.chart(frame.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS), TERRAIN, candidate));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkGeometry.chart(frame, alias, candidate));
    }
}
