package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class LogicalSectionKeyTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void sectionOwnershipFloorsAllThreeExactAxes() {
        var key = LogicalSectionKey.containing(GameplayPosition.blocks(SPACE, ExactInteger.of(-1), ExactInteger.of(-17), ExactInteger.of(32)));
        assertEquals(new LogicalSectionKey(SPACE, ExactInteger.ONE.negate(), ExactInteger.of(-2), ExactInteger.of(2)), key);
        assertEquals(GameplayPosition.blocks(SPACE, ExactInteger.ONE.negate(), ExactInteger.of(-17), ExactInteger.of(32)), key.block(15, 15, 0));
        assertThrows(IllegalArgumentException.class, () -> key.block(16, 0, 0));
    }

    @Test void overlappingFramesNameOneOwnerEvenAtSymbolicMagnitudes() {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var before = new SimulationOrigin(SPACE, huge, huge.negate());
        var after = new SimulationOrigin(SPACE, huge.add(ExactInteger.ONE), huge.negate().subtract(ExactInteger.ONE));
        var y = new VerticalOrigin(huge, 7);
        var first = LogicalSectionKey.inFrame(before, y, 2, 10, -3);
        var second = LogicalSectionKey.inFrame(after, y.shiftedPages(1), 2 - FrameConstants.SECTOR_CHUNKS, 10 - 16, -3 + FrameConstants.SECTOR_CHUNKS);
        assertEquals(first, second);
        assertEquals(before.chunkKey(new PhysicalChunkPosition(2, -3)), first.column());
    }
}
