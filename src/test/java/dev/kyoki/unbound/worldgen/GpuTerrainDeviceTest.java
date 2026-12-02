package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("physical-gpu")
class GpuTerrainDeviceTest {
    @Test void realPhysicalGpuMatchesEveryJavaGridComponentAcrossSignedChartBoundaries() throws Exception {
        var terrain = new VerticalTerrain(0x61c2d243a32771b2L, new SpaceId("unbound:overworld"), 2);
        var huge = BigInteger.valueOf(VerticalTerrain.TILE_BLOCKS).multiply(BigInteger.TEN.pow(30));
        try (var gpu = GpuTerrainDevice.open()) {
            var addresses = List.of(BigInteger.valueOf(252_304), BigInteger.valueOf(-8), huge.subtract(BigInteger.valueOf(8)));
            var contexts = addresses.stream().map(x -> terrain.at(x, huge.negate().subtract(BigInteger.valueOf(512)), x.negate())).toList();
            var grids = java.util.stream.IntStream.range(0, contexts.size())
                    .mapToObj(i -> contexts.get(i).grid(i * 51, 71 - i * 13)).toList();
            var first = gpu.submit(grids);
            // A different size and address catches accidental buffer or descriptor reuse.
            var secondGrid = contexts.get(2).grid(17, 53);
            var second = gpu.submit(List.of(secondGrid));
            var secondResult = gpu.collect(second)[0];
            assertEquals(secondGrid.points(), secondResult.length);
            for (int i = 0; i < secondResult.length; i++) {
                int x = (i % 3) * 8, y = (17 + i / 9) * 8, z = (i / 3 % 3) * 8;
                assertEquals(contexts.get(2).sample(x, y, z), secondResult[i]);
            }
            var batch = gpu.collect(first);
            assertEquals(grids.size(), batch.length);
            for (int g = 0; g < grids.size(); g++) {
                var grid = grids.get(g);
                var result = batch[g];
                assertEquals(grid.points(), result.length);
                for (int i = 0; i < result.length; i++) {
                    int dx = (i % 3) * 8, dy = (grid.firstRow() + i / 9) * 8, dz = (i / 3 % 3) * 8;
                    assertEquals(contexts.get(g).sample(dx, dy, dz), result[i], gpu.name() + " grid " + g + " point " + i);
                }
            }
            System.out.println("UNBOUND_TERRAIN_COMPUTE_DEVICE: " + gpu.name());
        }
    }
}
