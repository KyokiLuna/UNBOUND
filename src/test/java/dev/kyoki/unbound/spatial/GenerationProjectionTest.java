package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GenerationProjectionTest {
    @Test void verticalSourceCoordinatesAreBoundedBeforeExactConversion() {
        assertEquals(91, GenerationProjection.sampleY(BigInteger.ZERO, 91));
        assertEquals(91, GenerationProjection.sampleY(BigInteger.ONE, -1957));
        assertEquals(-40, GenerationProjection.sampleY(BigInteger.ONE.negate(), 2008));
        assertEquals(-1957, GenerationProjection.physicalY(BigInteger.ONE, 91));
        assertThrows(IllegalArgumentException.class, () -> GenerationProjection.sampleY(BigInteger.TEN.pow(100), 0));
        assertThrows(IllegalArgumentException.class, () -> GenerationProjection.sampleY(BigInteger.TEN.pow(100).negate(), 0));
    }

    @Test void logicalStructureCellsProjectTheSameCandidateAcrossFramesAtHugeMagnitudes() {
        SpaceId space = new SpaceId("unbound:overworld");
        var first = new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var second = new SimulationOrigin(space, first.sectorX().toBigIntegerExact().add(BigInteger.ONE), first.sectorZ().toBigIntegerExact().subtract(BigInteger.ONE));
        var a = GenerationStructureCell.containing(first, -15, 17, 34).candidate(3, 8);
        var b = GenerationStructureCell.containing(second, -15 - FrameConstants.SECTOR_CHUNKS, 17 + FrameConstants.SECTOR_CHUNKS, 34).candidate(3, 8);
        assertEquals(first.chunkKey(a), second.chunkKey(b));
        assertThrows(IllegalArgumentException.class, () -> GenerationStructureCell.containing(first, 0, 0, 34).candidate(34, 0));
    }
}
