package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VerticalTerrainTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void profilesSelectRealInfiniteTerrainWithoutNarrowingLogicalY() {
        BigInteger huge = BigInteger.TEN.pow(100);
        assertTrue(VerticalTerrain.Profile.OVERWORLD.extendsAt(huge.negate()));
        assertFalse(VerticalTerrain.Profile.OVERWORLD.extendsAt(huge));
        assertTrue(VerticalTerrain.Profile.AMPLIFIED.extendsAt(huge));
        assertTrue(VerticalTerrain.Profile.NETHER.extendsAt(huge));
        assertTrue(VerticalTerrain.Profile.NETHER.extendsAt(huge.negate()));
        assertFalse(VerticalTerrain.Profile.END.extendsAt(huge));
        assertFalse(VerticalTerrain.Profile.END.extendsAt(huge.negate()));
        assertFalse(VerticalTerrain.Profile.OVERWORLD.extendsAt(BigInteger.valueOf(-64)));
        assertTrue(VerticalTerrain.Profile.OVERWORLD.extendsAt(BigInteger.valueOf(-65)));
    }

    @Test void independentChartsAgreeAtIdenticalLogicalPositionsIncludingTileCorners() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        BigInteger huge = BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(VerticalTerrain.TILE_BLOCKS));
        for (int sign : new int[]{-1, 1}) {
            BigInteger base = huge.multiply(BigInteger.valueOf(sign));
            var a = terrain.at(base.subtract(BigInteger.valueOf(10)), base, base.add(BigInteger.valueOf(31)));
            var b = terrain.at(base.add(BigInteger.valueOf(2000)), base.subtract(BigInteger.valueOf(2048)), base.subtract(BigInteger.valueOf(2000)));
            for (int y : new int[]{-2049, -2048, -1, 0, 1, 2047, 2048}) {
                var expected = a.sample(10, y, -31);
                var actual = b.sample(-2000, y + 2048, 2000);
                assertEquals(expected, actual, "chart translation at " + sign + ":" + y);
            }
        }
    }

    @Test void capturedAtlasMatchesAbsoluteMappingThroughSymbolicTileCrossings() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var atlas = new GenerationAtlas(34157L, SPACE, 1);
        var huge = ExactInteger.parse("2^(10^100)");
        int sector = FrameConstants.SECTOR_BLOCKS;
        for (int sign : new int[]{-1, 1}) {
            var a = sign < 0 ? huge.negate() : huge;
            var origin = new SimulationOrigin(SPACE, a, a.negate().subtract(ExactInteger.ONE));
            var vertical = new VerticalOrigin(a);
            var captured = terrain.frameMapping(atlas.map(origin, vertical, 0, 0).address());
            for (int[] offsets : new int[][]{{0, 0, sector - 8}, {-8, -8, sector}, {-16, 8, sector + 8}}) {
                var absolute = terrain.map(origin, vertical, offsets[0], offsets[1], offsets[2]);
                var local = captured.map(offsets[0], offsets[1], offsets[2]);
                assertEquals(absolute.sample(0, 0, 0), local.sample(0, 0, 0));
                assertEquals(absolute.sample(12, 15, -8), local.sample(12, 15, -8));
                var aGrid = absolute.grid(0, 4);
                var bGrid = local.grid(0, 4);
                assertEquals(aGrid.x(), bGrid.x());
                assertEquals(aGrid.y(), bGrid.y());
                assertEquals(aGrid.z(), bGrid.z());
                assertEquals(aGrid.points(), bGrid.points());
                assertEquals(aGrid.seedCount(), bGrid.seedCount());
                for (int j = 0; j < aGrid.seedCount(); j++) assertEquals(aGrid.seed(j), bGrid.seed(j));
            }
        }
    }

    @Test void materialOnlySamplingKeepsCombinedBitsAtInteriorAndSignedSymbolicSeams() {
        var terrain = new VerticalTerrain(34157L, SPACE, 1);
        var huge = ExactInteger.parse("2^(10^100)");
        int tile = VerticalTerrain.TILE_BLOCKS;
        var interior = terrain.at(ExactInteger.of(tile / 2), ExactInteger.of(-tile / 2), ExactInteger.of(3L * tile / 2));
        for (int i : new int[]{-8, 0, 8})
            assertEquals(Double.doubleToRawLongBits(interior.sample(i, -i, i).material()),
                    Double.doubleToRawLongBits(interior.material(i, -i, i)));
        for (var corner : new ExactInteger[]{ExactInteger.ZERO, huge, huge.negate()}) {
            var combined = terrain.at(corner, corner.negate(), corner.subtract(ExactInteger.ONE));
            var material = terrain.at(corner, corner.negate(), corner.subtract(ExactInteger.ONE));
            for (int x : new int[]{-2049, -2048, -1, 0, 1, 2047, 2048, 2049})
                for (int y : new int[]{-2049, -8, 0, 8, 2049})
                    for (int z : new int[]{-2049, -1, 0, 1, 2049})
                        assertEquals(Double.doubleToRawLongBits(combined.sample(x, y, z).material()),
                                Double.doubleToRawLongBits(material.material(x, y, z)));
        }
    }

    @Test void yIdentityDoesNotFoldIntoRepeatingNativeSlabs() {
        var terrain = new VerticalTerrain(123, SPACE, 1);
        var a = terrain.at(BigInteger.ZERO, BigInteger.TEN.pow(100).negate(), BigInteger.ZERO);
        var b = terrain.at(BigInteger.ZERO, BigInteger.TEN.pow(100).negate().subtract(BigInteger.valueOf(2048)), BigInteger.ZERO);
        assertNotEquals(a.sample(0, 0, 0), b.sample(0, 0, 0));
        int solid = 0, air = 0;
        for (int y = 0; y < 4096; y += 8) {
            if (a.sample(177, y, -63).undergroundDensity() > 0) solid++; else air++;
        }
        assertTrue(solid > 0 && air > 0, "underground has both rock and caves");
    }

    @Test void unboundedStratumSelectsOnlyBoundedWindowEndpoints() {
        BigInteger huge = BigInteger.TEN.pow(100);
        assertEquals(new Stratum.PhysicalBand(-2032, 2032), Stratum.ALL.physicalBand(huge, -2032, 2032).orElseThrow());
        var lower = new Stratum.Below(BigInteger.valueOf(320));
        assertEquals(new Stratum.PhysicalBand(-2032, 2032), lower.physicalBand(huge.negate(), -2032, 2032).orElseThrow());
        assertTrue(lower.physicalBand(huge, -2032, 2032).isEmpty());
    }
}
