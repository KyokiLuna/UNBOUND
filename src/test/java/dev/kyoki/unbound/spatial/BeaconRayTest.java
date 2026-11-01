package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class BeaconRayTest {
    @Test void exactRowFramesCoverNegativeAndSymbolicSectionsWithoutNarrowingTheirMagnitude() {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        for (var section : new ExactInteger[]{ExactInteger.of(-17), ExactInteger.of(-1), ExactInteger.ZERO,
                ExactInteger.of(15), ExactInteger.of(16), huge, huge.negate().subtract(ExactInteger.ONE)}) {
            var row = BeaconRay.row(section);
            assertTrue(row.bottomY() >= 0 && row.bottomY() <= 240);
            assertEquals(section.multiply(ExactInteger.of(16)), row.vertical().originBlock().add(ExactInteger.of(row.bottomY())));
        }
    }
    @Test void endLowerVoidJumpsDirectlyToItsNativeBandAndProceduralProfilesNeverUseTheVoidTerminal() {
        var below = ExactInteger.pow2(ExactInteger.TEN.pow(100)).negate();
        assertEquals(ExactInteger.ZERO, BeaconRay.first(VerticalTerrain.Profile.END, 0, below));
        assertEquals(below, BeaconRay.first(VerticalTerrain.Profile.NETHER, 0, below));
        assertFalse(BeaconRay.openAbove(VerticalTerrain.Profile.END, 256, ExactInteger.of(15)));
        assertTrue(BeaconRay.openAbove(VerticalTerrain.Profile.END, 256, ExactInteger.of(16)));
        assertTrue(BeaconRay.openAbove(VerticalTerrain.Profile.OVERWORLD, 320, ExactInteger.of(20)));
        assertFalse(BeaconRay.openAbove(VerticalTerrain.Profile.AMPLIFIED, 320, ExactInteger.TEN.pow(100)));
        assertFalse(BeaconRay.openAbove(VerticalTerrain.Profile.NETHER, 128, ExactInteger.TEN.pow(100)));
    }
}
