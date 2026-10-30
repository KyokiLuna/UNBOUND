package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GenerationStructureGridTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final int[] SPACINGS = {1, 2, 3, 17, 27, 31, 34, 64, 127, 4096};

    @Test void capturedResiduesMatchDirectCellsAcrossSignedBoundariesAndTheNativeQueryHalo() {
        BigInteger far = BigInteger.TEN.pow(100);
        int edge = PhysicalChunkPosition.LIMIT + GenerationChunkPosition.QUERY_HALO_CHUNKS;
        for (int sign : new int[]{-1, 1}) {
            var origin = new SimulationOrigin(SPACE, far.multiply(BigInteger.valueOf(sign)), far.negate());
            var grid = new GenerationStructureCell.Grid(origin);
            for (int spacing : SPACINGS) {
                for (int x : new int[]{-edge, -edge + 1, -4097, -4096, -35, -34, -1, 0, 1, 33, 34, 4096, edge - 1})
                    sameCell(GenerationStructureCell.containing(origin, x, -x - 1, spacing),
                            grid.containing(x, -x - 1, spacing), spacing);
            }
        }
    }

    @Test void sparseCapturedGridsRetainDirectPlacementAndFrameTranslation() {
        ExactInteger huge = ExactInteger.pow2(ExactInteger.of(2147483648L));
        var origin = new SimulationOrigin(SPACE, huge.add(ExactInteger.of(37)), huge.negate().add(ExactInteger.of(17)));
        var moved = origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var grid = new GenerationStructureCell.Grid(origin);
        var translated = new GenerationStructureCell.Grid(moved);
        for (int spacing : SPACINGS) {
            for (int x : new int[]{-4097, -65, -64, -1, 0, 1, 63, 64, 4096}) {
                int z = -x - 1;
                var direct = GenerationStructureCell.containing(origin, x, z, spacing);
                var captured = grid.containing(x, z, spacing);
                sameCell(direct, captured, spacing);
                var shifted = translated.containing(x - FrameConstants.SECTOR_CHUNKS, z + FrameConstants.SECTOR_CHUNKS, spacing);
                sameCell(GenerationStructureCell.containing(moved, x - FrameConstants.SECTOR_CHUNKS,
                        z + FrameConstants.SECTOR_CHUNKS, spacing), shifted, spacing);
                assertEquals(captured.physicalBlockX() - FrameConstants.SECTOR_BLOCKS, shifted.physicalBlockX());
                assertEquals(captured.physicalBlockZ() + FrameConstants.SECTOR_BLOCKS, shifted.physicalBlockZ());
            }
        }
    }

    @Test void recursiveExponentGridsAgreeWithTheDirectExactOracleAtSelectedPoints() {
        ExactInteger huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var origin = new SimulationOrigin(SPACE, huge, huge.negate().add(ExactInteger.of(17)));
        var grid = new GenerationStructureCell.Grid(origin);
        for (int spacing : new int[]{3, 34, 4096}) {
            for (int x : new int[]{-37, 0, 91})
                sameCell(GenerationStructureCell.containing(origin, x, 17 - x, spacing),
                        grid.containing(x, 17 - x, spacing), spacing);
        }
    }

    @Test void capturedGridsKeepSpacingQueryAndCandidateBoundsStrict() {
        var origin = SimulationOrigin.zero(SPACE);
        var grid = new GenerationStructureCell.Grid(origin);
        for (int spacing : new int[]{Integer.MIN_VALUE, -1, 0, 4097, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> GenerationStructureCell.containing(origin, 0, 0, spacing));
            assertThrows(IllegalArgumentException.class, () -> grid.containing(0, 0, spacing));
        }
        int edge = PhysicalChunkPosition.LIMIT + GenerationChunkPosition.QUERY_HALO_CHUNKS;
        for (int x : new int[]{-edge - 1, edge}) {
            assertThrows(IllegalArgumentException.class, () -> GenerationStructureCell.containing(origin, x, 0, 27));
            assertThrows(IllegalArgumentException.class, () -> grid.containing(x, 0, 27));
            assertThrows(IllegalArgumentException.class, () -> grid.containing(0, x, 27));
        }
        var cell = grid.containing(PhysicalChunkPosition.LIMIT - 1, 0, 27);
        var sample = cell.samplingCandidate(26, 0);
        assertTrue(sample.x() >= PhysicalChunkPosition.LIMIT);
        assertThrows(IllegalArgumentException.class, () -> cell.candidate(26, 0));
        assertThrows(IllegalArgumentException.class, () -> cell.samplingCandidate(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> cell.samplingCandidate(0, 27));
    }

    private static void sameCell(GenerationStructureCell expected, GenerationStructureCell actual, int spacing) {
        assertEquals(expected.physicalBlockX(), actual.physicalBlockX());
        assertEquals(expected.physicalBlockZ(), actual.physicalBlockZ());
        assertEquals(expected.samplingCandidate(0, 0), actual.samplingCandidate(0, 0));
        assertEquals(expected.samplingCandidate(spacing - 1, spacing - 1), actual.samplingCandidate(spacing - 1, spacing - 1));
    }
}
