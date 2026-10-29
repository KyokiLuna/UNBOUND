package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Guards the relationships the rest of the spatial layer silently relies on (DECISIONS.md D6). */
class FrameConstantsTest {
    @Test void sectorIsPowerOfTwoAndChunkAndRegionAligned() {
        int s = FrameConstants.SECTOR_BLOCKS;
        assertEquals(1, Integer.bitCount(s));
        assertEquals(0, s % 16);
        assertEquals(0, s % 512);
        assertEquals(s, LogicalAxis.SECTOR_BLOCKS);
    }
    @Test void thresholdLeavesHysteresis() {
        int s = FrameConstants.SECTOR_BLOCKS, t = FrameConstants.REBASE_THRESHOLD_BLOCKS;
        assertTrue(t > s / 2 && t <= s, "threshold must be in (sector/2, sector]");
        assertEquals(t, RebasePolicy.DEFAULT_THRESHOLD);
        assertDoesNotThrow(() -> new RebasePolicy(t));
    }
    @Test void physicalCoordinatesStayFarInsideVanillaAndFloatPrecisionLimits() {
        long worstPhysical = (long) FrameConstants.SECTOR_BLOCKS * 2; // threshold overshoot + loaded-area margin
        assertTrue(worstPhysical < (1L << 22), "physical coordinates must stay below 2^22 for double/float exactness headroom");
        assertTrue(worstPhysical < PhysicalPosition.HORIZONTAL_LIMIT);
    }
    @Test void verticalSectorIsAlignedAndInsideDimensionHeight() {
        int y = FrameConstants.Y_SECTOR_BLOCKS;
        assertEquals(1, Integer.bitCount(y));
        assertEquals(0, y % 16);
        assertTrue(y > 0 && y <= 4064, "vertical sector must fit in a vanilla dimension height (4064)");
        assertTrue(FrameConstants.Y_REBASE_THRESHOLD_BLOCKS > y / 2 && FrameConstants.Y_REBASE_THRESHOLD_BLOCKS <= y);
    }
}
