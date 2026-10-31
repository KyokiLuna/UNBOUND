package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenerationAtlasBlendTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void primitiveBlendMatchesOrderedSampleReferenceBitsAcrossSignedBordersCornersAndSymbolicCharts() {
        var atlas = new GenerationAtlas(731, SPACE, 2);
        var huge = ExactInteger.parse("2^(10^100)");
        var origins = List.of(SimulationOrigin.zero(SPACE), new SimulationOrigin(SPACE, ExactInteger.of(-17), ExactInteger.of(31)),
                new SimulationOrigin(SPACE, huge.negate().add(ExactInteger.of(37)), huge.add(ExactInteger.of(11))));
        int tile = GenerationAtlas.TILE_BLOCKS;
        int[] coordinates = {-tile - 2049, -tile, -2049, -2048, -2047, -1, 0, 1, 2047, 2048, 2049, 10000,
                tile - 2049, tile - 2048, tile - 2047, tile - 1, tile, tile + 1};
        for (var origin : origins) {
            var context = atlas.map(origin, new VerticalOrigin(huge.negate(), 5), 0, 0);
            for (int unit : new int[]{1, 16, 64}) {
                GenerationAtlas.Noise3D nativeCoordinates = (x, y, z) -> field(Math.floorDiv(x, unit), y, Math.floorDiv(z, unit));
                for (int y : new int[]{-37, 0, 91}) for (int x : coordinates) for (int z : coordinates) {
                    int dx = x - context.address().localX(), dz = z - context.address().localZ();
                    double expected = 0;
                    for (var sample : context.samples(dx, dz)) expected += sample.weight() * nativeCoordinates.sample(sample.noiseX(), y, sample.noiseZ());
                    double actual = context.blend(dx, y, dz, nativeCoordinates);
                    assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual),
                            "ordered native chart blend at " + x + "," + y + "," + z + " unit=" + unit);
                }
            }
        }
    }

    @Test void primitiveCallbackOrderCoordinatesAndCheckedOffsetsMatchTheExistingSampleApi() {
        var atlas = new GenerationAtlas(19, SPACE, 2);
        var context = atlas.map(SimulationOrigin.zero(SPACE), ExactInteger.ZERO, 23, -37);
        for (int[] point : new int[][]{{-1, 0}, {0, 0}, {2048, -2048}, {10000, 20000}, {-2049, 2049}}) {
            int dx = point[0] - context.address().localX(), dz = point[1] - context.address().localZ();
            var expected = context.samples(dx, dz).stream().map(sample -> List.of(sample.noiseX(), -37, sample.noiseZ())).toList();
            var observed = new ArrayList<List<Integer>>();
            context.blend(dx, -37, dz, (x, y, z) -> { observed.add(List.of(x, y, z)); return -0.0; });
            assertEquals(expected, observed, "the callback must run in the accepted X-then-Z contribution order");
            assertEquals(0L, Double.doubleToRawLongBits(context.blend(dx, -37, dz, (x, y, z) -> -0.0)),
                    "the interior shortcut must retain the original addition to positive zero");
        }
        assertThrows(ArithmeticException.class, () -> context.samples(Integer.MAX_VALUE, 0));
        assertThrows(ArithmeticException.class, () -> context.blend(Integer.MAX_VALUE, 0, 0, GenerationAtlasBlendTest::field));
    }

    private static double field(int x, int y, int z) {
        return Math.sin(x * .00391) + Math.cos(z * .00073) - y * .03125;
    }
}
