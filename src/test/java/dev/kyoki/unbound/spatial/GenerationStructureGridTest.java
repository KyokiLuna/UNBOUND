package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GenerationStructureGridTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final int[] SPACINGS = {1, 2, 3, 17, 27, 31, 34, 64, 127, 4096};

    @Test void firstSpacingLookupAvoidsConstructingThePeriodicQuotient() {
        var power = BigInteger.TEN.pow(100);
        var huge = ExactInteger.pow2(ExactInteger.of(power));
        var origin = new SimulationOrigin(SPACE, huge.add(ExactInteger.of(37)), huge.negate().subtract(ExactInteger.of(3)));
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        int[] spacings = {3, 17, 34, 64, 4096};
        var cells = new GenerationStructureCell[spacings.length];
        for (int pass = 0; pass < 3; pass++) {
            long start = System.nanoTime(), before = bean.getCurrentThreadAllocatedBytes();
            var grid = new GenerationStructureCell.Grid(origin);
            for (int i = 0; i < spacings.length; i++) cells[i] = grid.containing(-91, 13, spacings[i]);
            long bytes = bean.getCurrentThreadAllocatedBytes() - before;
            System.out.println("UNBOUND_SPREAD_COLD bytes=" + bytes + " nanos=" + (System.nanoTime() - start));
            for (int i = 0; i < spacings.length; i++) {
                var size = BigInteger.valueOf(spacings[i]);
                var sector = BigInteger.TWO.modPow(power, size);
                assertAxis(sector.add(BigInteger.valueOf(37)), -91, size, cells[i].physicalBlockX());
                assertAxis(sector.negate().subtract(BigInteger.valueOf(3)), 13, size, cells[i].physicalBlockZ());
            }
            if (pass == 2) assertTrue(bytes < 2 * 1024 * 1024, "first placements allocated " + bytes);
        }
    }

    private static void assertAxis(BigInteger sector, int chunk, BigInteger spacing, int actual) {
        int offset = sector.shiftLeft(13).add(BigInteger.valueOf(chunk)).mod(spacing).intValueExact();
        assertEquals((chunk - offset) * 16, actual);
    }

    @Test void namedSectorsKeepTheStoredChartOffsetsWithoutChangingOwners() {
        var frame = new SimulationOrigin(SPACE, ExactInteger.parse("TREE(3)/8-37"), ExactInteger.parse("-TREE(3)/3+5"));
        var grid = new GenerationStructureCell.Grid(frame);
        for (int width : SPACINGS) for (int x : new int[]{-34, -1, 0, 1, 34}) {
            var cell = grid.containing(x, -x, width);
            assertAxis(BigInteger.valueOf(-37), x, BigInteger.valueOf(width), cell.physicalBlockX());
            assertAxis(BigInteger.valueOf(5), -x, BigInteger.valueOf(width), cell.physicalBlockZ());
            sameCell(GenerationStructureCell.containing(frame, x, -x, width), cell, width);
        }
    }

    @Test void allNativeWidthsKeepBothSignedCellFacesAndIndependentSmallRemainders() {
        var exponent = BigInteger.TEN.pow(100);
        var p = ExactInteger.parse("10^(10^100)");
        var frame = new SimulationOrigin(SPACE, p.add(ExactInteger.of(37)), p.negate().subtract(ExactInteger.of(3)));
        var grid = new GenerationStructureCell.Grid(frame);
        var random = new java.util.Random(236711);
        var finite = BigInteger.ONE.shiftLeft(16385).subtract(BigInteger.ONE.shiftLeft(8193))
                .add(new BigInteger(4101, random));
        var positive = ExactInteger.of(finite);
        var negative = positive.negate();
        for (int width = 1; width <= 4096; width++) {
            var size = BigInteger.valueOf(width);
            assertEquals(finite.mod(size).intValueExact(), positive.floorRemainder(width));
            assertEquals(finite.negate().mod(size).intValueExact(), negative.floorRemainder(width));
            var sector = BigInteger.TEN.modPow(exponent, size);
            var sx = sector.add(BigInteger.valueOf(37));
            var sz = sector.negate().subtract(BigInteger.valueOf(3));
            int x = -sx.shiftLeft(13).mod(size).intValueExact();
            int z = -sz.shiftLeft(13).mod(size).intValueExact();
            for (int step : new int[]{-1, 0, 1, 0, -1}) {
                var cell = grid.containing(x + step, z - step, width);
                assertAxis(sx, x + step, size, cell.physicalBlockX());
                assertAxis(sz, z - step, size, cell.physicalBlockZ());
            }
        }
        for (int width : new int[]{4097, 16381, 32767, 32768, 32769, Integer.MAX_VALUE})
            assertEquals(finite.negate().mod(BigInteger.valueOf(width)).intValueExact(), negative.floorRemainder(width));
    }

    @Test void sparseSpacingQueriesReuseBoundedRadixWeights() {
        var power = BigInteger.TEN.pow(100);
        var n = ExactInteger.pow2(ExactInteger.of(power)).subtract(ExactInteger.of(3));
        int[] widths = {5, 17, 27, 34, 63, 127, 4095};
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var actual = new int[widths.length];
        for (int pass = 0; pass < 3; pass++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < widths.length; i++) actual[i] = n.floorRemainder(widths[i]);
            long bytes = bean.getCurrentThreadAllocatedBytes() - before;
            for (int i = 0; i < widths.length; i++) {
                var size = BigInteger.valueOf(widths[i]);
                assertEquals(BigInteger.TWO.modPow(power, size).subtract(BigInteger.valueOf(3)).mod(size).intValueExact(), actual[i]);
            }
            System.out.println("UNBOUND_SPREAD_WEIGHTS bytes=" + bytes);
            if (pass == 2) assertTrue(bytes < 512 * 1024, "radix weights allocated " + bytes);
        }
    }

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
