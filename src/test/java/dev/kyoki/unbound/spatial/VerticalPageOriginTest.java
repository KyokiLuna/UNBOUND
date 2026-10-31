package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class VerticalPageOriginTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void pageCarryUsesFloorSemanticsWithoutChangingLogicalSectorUnits() {
        assertEquals(2048, LogicalVerticalAxis.SECTOR_BLOCKS);
        assertEquals(new VerticalOrigin(ExactInteger.ZERO, 7), new VerticalOrigin(ExactInteger.ONE, -1));
        assertEquals(new VerticalOrigin(ExactInteger.ONE, 0), new VerticalOrigin(ExactInteger.ZERO, 8));
        assertEquals(ExactInteger.of(-256), VerticalOrigin.zero().shiftedPages(-1).originBlock());
        assertEquals(VerticalOrigin.zero(), VerticalOrigin.zero().shiftedPages(-1).shiftedPages(1));
        assertEquals(ExactInteger.of(256).multiply(ExactInteger.of(Integer.MAX_VALUE)),
                VerticalOrigin.zero().shiftedPages(Integer.MAX_VALUE).originBlock());
    }

    @Test void symbolicOriginRetainsFractionsAcrossPositiveAndNegativePageShifts() {
        var far = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        for (var sector : new ExactInteger[]{far, far.negate()}) {
            var before = new VerticalOrigin(sector, 7);
            var after = before.shiftedPages(1);
            var logical = before.toLogical(129.125);
            assertEquals(logical, after.toLogical(-126.875));
            assertEquals(-126.875, after.toPhysical(logical));
            assertEquals(before, after.shiftedPages(-1));
            assertEquals(ExactInteger.of(256), after.originBlock().subtract(before.originBlock()));
        }
    }

    @Test void gameplayCaptureAndSamplingUseTheWholeVerticalOrigin() {
        var vertical = new VerticalOrigin(ExactInteger.ONE.negate(), 7);
        var point = GameplayPosition.capture(SPACE, ExactInteger.ZERO, vertical, ExactInteger.ZERO, 3.5, 17.25, -5.5);
        assertEquals(ExactInteger.of(-239), point.y().absoluteBlock());
        assertEquals(new PhysicalPosition(3.5, 17.25, -5.5), point.project(ExactInteger.ZERO, vertical, ExactInteger.ZERO));
        assertEquals(-239, GenerationProjection.sampleY(vertical, 17));
        assertEquals(-256, GenerationProjection.verticalOffset(vertical));
        assertEquals(273, GenerationProjection.physicalY(vertical, 17));
        assertEquals(32, GenerationProjection.physicalYClamped(vertical, 17, -32, 32));
        assertThrows(IllegalArgumentException.class, () -> GenerationProjection.sampleY(
                new VerticalOrigin(ExactInteger.pow2(ExactInteger.TEN.pow(100)), 3), 0));
    }

    @Test void generationAdaptersKeepTheSameLogicalBandTerrainAndPositionSeeds() {
        var before = VerticalOrigin.zero();
        var after = before.shiftedPages(1);
        assertEquals(new Stratum.PhysicalBand(-320, 64), Stratum.VANILLA.physicalBand(after, -768, 768).orElseThrow());
        assertEquals(4, DebugGalleryAddress.row(after, 260, -768, 768).orElseThrow());
        var window = VerticalTerrain.window(VerticalTerrain.Profile.AMPLIFIED, after, -768, 768);
        assertEquals(-320, window.nativeBottom());
        assertEquals(64, window.nativeTop());
        var horizontal = SimulationOrigin.zero(SPACE);
        var terrain = new VerticalTerrain(19487, SPACE, 1);
        assertEquals(terrain.map(horizontal, before, 31, 400, -17).sample(3, 5, 7),
                terrain.map(horizontal, after, 31, 144, -17).sample(3, 5, 7));
        var atlas = new GenerationAtlas(19487, SPACE, 2);
        assertEquals(ExactInteger.of(401), atlas.map(horizontal, after, 31, -17).address().logicalY(145));
        long expected = atlas.seed(horizontal, before, 31, 47, 3, 400, -17);
        assertEquals(expected, atlas.seed(horizontal, after, 31, 47, 3, 144, -17));
        assertEquals(expected, atlas.positionSeeds(horizontal, after).seed(31, 47, 3, 144, -17));
    }
}
