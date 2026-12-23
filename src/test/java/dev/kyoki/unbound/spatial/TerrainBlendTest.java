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
