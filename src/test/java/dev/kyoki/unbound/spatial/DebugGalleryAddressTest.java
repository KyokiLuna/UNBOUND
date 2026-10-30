package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class DebugGalleryAddressTest {
    @Test void finiteGalleryLookupIsAtTheLogicalOriginAndRejectsDistantSymbolicAxes() {
        var space = new SpaceId("unbound:overworld");
        var moved = new SimulationOrigin(space, ExactInteger.ONE, ExactInteger.ONE.negate());
        assertEquals(new DebugGalleryAddress.Column(79, 31),
                DebugGalleryAddress.column(moved, 79 - FrameConstants.SECTOR_BLOCKS, 31 + FrameConstants.SECTOR_BLOCKS, 1000).orElseThrow());
        var huge = ExactInteger.parse("2^(10^100)");
        for (int sign : new int[]{-1, 1}) {
            var far = new SimulationOrigin(space, huge.multiply(ExactInteger.of(sign)), huge);
            assertTrue(DebugGalleryAddress.column(far, 1, 1, 1000).isEmpty());
        }
        assertTrue(DebugGalleryAddress.column(SimulationOrigin.zero(space), 0, 1, 1000).isEmpty());
        assertTrue(DebugGalleryAddress.column(SimulationOrigin.zero(space), 1001, 1, 1000).isEmpty());
    }

    @Test void exactRowsDistinguishWindowEdgesAndDistantSlabs() {
        assertEquals(60, DebugGalleryAddress.row(ExactInteger.ZERO, 60, 60, 61).orElseThrow());
        assertTrue(DebugGalleryAddress.row(ExactInteger.ZERO, 60, 61, 80).isEmpty());
        assertTrue(DebugGalleryAddress.row(ExactInteger.ZERO, 70, 0, 70).isEmpty());
        assertEquals(70 - FrameConstants.Y_SECTOR_BLOCKS,
                DebugGalleryAddress.row(ExactInteger.ONE, 70, -2032, 2032).orElseThrow());
        var huge = ExactInteger.parse("2^(10^100)");
        assertTrue(DebugGalleryAddress.row(huge, 70, -2032, 2032).isEmpty());
        assertTrue(DebugGalleryAddress.row(huge.negate(), 60, -2032, 2032).isEmpty());
    }
}
