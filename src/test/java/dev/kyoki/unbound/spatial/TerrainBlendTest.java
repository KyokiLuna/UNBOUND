package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class TerrainBlendTest {
    private static final int TILE = VerticalTerrain.TILE_BLOCKS;
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void allBlendAxesKeepOriginalDensityMaterialAndDeviceSeedBits() throws Exception {
        // Fingerprint of the array-based sampler at 70c04e1, in the order below.
        var digest = MessageDigest.getInstance("SHA-256");
        var bits = ByteBuffer.allocate(32);
        var near = new int[]{-2049,-2048,-2047,-1,0,1,2047,2048,2049};
        var huge = ExactInteger.parse("2^(10^100)");
        for (var identity : CoordinateIdentity.values()) {
            var terrain = new VerticalTerrain(34157L, SPACE, 1, identity);
            for (var origin : new ExactInteger[]{ExactInteger.ZERO, huge, huge.negate()}) {
                var c = terrain.at(origin, origin.negate(), origin);
                for (int x : near) for (int y : near) for (int z : near) {
                    var sample = c.sample(x,y,z);
                    bits.clear().putDouble(sample.undergroundDensity()).putDouble(sample.landmassDensity())
                            .putDouble(sample.material()).putDouble(c.material(x,y,z));
                    digest.update(bits.array());
                }
                for (int d : new int[]{-2049, -8, 0, 2048, TILE / 2}) {
                    var shifted = terrain.at(origin.add(ExactInteger.of(d)), origin, origin.negate());
                    var grid = shifted.grid(new VerticalTerrain.GridRows(0, 510, 245, 16));
                    for (int i = 0; i < grid.seedCount(); i++)
                        digest.update(bits.clear().putLong(grid.seed(i)).flip());
                }
            }
        }
        assertEquals("7a2a06d9be1fc4708113488a58ce44e83bd014ada9f65bf4d89674f513451908",
                HexFormat.of().formatHex(digest.digest()));
    }

    @Test void alignedSeamsReuseBlendWeightsAcrossBothTileEdges() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var atlas = new GenerationAtlas(34157L, SPACE, 1);
        var zero = java.math.BigInteger.ZERO;
        var frame = terrain.frameMapping(atlas.address(zero, zero, zero));
        var origin = frame.map(0, 0, 0);
        int step = VerticalTerrain.GRID_STEP;
        var previous = frame.map(-step, -step, -step);
        // Warm both seed neighborhoods. The same absolute samples must be bit-identical
        // even though the contributions use different relative tile numbers.
        for (int d = -2048; d <= 2048; d += step) {
            var expected = origin.sample(d, -d, 0);
            assertEquals(expected, previous.sample(d + step, step - d, step));
            assertEquals(expected.material(), origin.material(d, -d, 0));
            assertEquals(expected.material(), previous.material(d + step, step - d, step));
        }
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled(), "terrain allocation check requires allocation counters");
        long thread = Thread.currentThread().getId();
        double sum = 0;
        long start = bean.getThreadAllocatedBytes(thread);
        for (int d = -2048; d <= 2048; d += step) {
            sum += origin.sample(d, -d, 0).material() + origin.material(d, -d, 0);
            sum += previous.sample(d + step, step - d, step).material()
                    + previous.material(d + step, step - d, step);
        }
        long bytes = bean.getThreadAllocatedBytes(thread) - start;
        assertTrue(Double.isFinite(sum));
        int count = 2 * (4096 / step + 1);
        // Allow a Sample record plus VM overhead, without six fresh blend arrays.
        assertTrue(bytes >= 0 && bytes < count * 96L, "bytes per full and material sample: " + bytes / count);
    }

    @Test void farLocalOffsetsCannotAliasNearSeedsOrOverflowAtIntegerLimits() {
        var terrain = new VerticalTerrain(-19, SPACE, 1);
        var chart = terrain.at(ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ZERO);
        for (int t : new int[]{0, -TILE, TILE, 2*TILE, -2*TILE, Integer.MAX_VALUE, Integer.MIN_VALUE, 0}) {
            var other = terrain.at(ExactInteger.of(t), ExactInteger.of(~t), ExactInteger.of(t));
            assertEquals(other.sample(0,0,0), chart.sample(t,~t,t));
            assertEquals(other.material(0,0,0), chart.material(t,~t,t));
        }
    }
}
