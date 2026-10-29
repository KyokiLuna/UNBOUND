package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SnapshotWindowTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");

    @Test void explicitColumnsFollowIndependentHugeSignedChunkOracle() {
        var x = BigInteger.TEN.pow(200).negate(); var z = BigInteger.TEN.pow(180);
        var frame = new SimulationOrigin(SPACE, x, z);
        var positions = List.of(new PhysicalChunkPosition(-FrameConstants.SECTOR_CHUNKS - 1, FrameConstants.SECTOR_CHUNKS), new PhysicalChunkPosition(FrameConstants.SECTOR_CHUNKS, -FrameConstants.SECTOR_CHUNKS - 1),
                new PhysicalChunkPosition(-1, -1), new PhysicalChunkPosition(0, 0));
        var window = new SnapshotWindow(frame, positions);
        for (var position : positions) {
            var expected = new LogicalChunkKey(SPACE, x.multiply(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS)).add(BigInteger.valueOf(position.x())),
                    z.multiply(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS)).add(BigInteger.valueOf(position.z())));
            assertTrue(window.contains(expected)); assertTrue(window.contains(position));
            assertEquals(position, frame.physicalChunk(expected));
        }
        assertFalse(window.contains(new LogicalChunkKey(new SpaceId("minecraft:the_end"), x, z)));
        assertFalse(window.contains(frame.chunkKey(new PhysicalChunkPosition(1, 1))));
    }

    @Test void columnOwnershipIsImmutableAndCanonicalRegardlessOfInputOrder() {
        var input = new ArrayList<>(List.of(new PhysicalChunkPosition(3, -4), new PhysicalChunkPosition(-2, 5)));
        var window = new SnapshotWindow(SimulationOrigin.zero(SPACE), input); input.clear();
        assertEquals(List.of(new PhysicalChunkPosition(-2, 5), new PhysicalChunkPosition(3, -4)), window.columns());
        assertThrows(UnsupportedOperationException.class, () -> window.columns().clear());
        assertThrows(UnsupportedOperationException.class, () -> window.logicalColumns().clear());
        assertThrows(IllegalArgumentException.class, () -> new SnapshotWindow(window.frame(), List.of(window.columns().get(0), window.columns().get(0))));
        assertThrows(IllegalArgumentException.class, () -> new SnapshotWindow(window.frame(), List.of()));
    }

    @Test void finiteParticipationBoundIsEnforcedBeforeCreatingAnUnboundedIndex() {
        var input = new ArrayList<PhysicalChunkPosition>();
        for (int i = 0; i < SnapshotWindow.MAX_COLUMNS; i++) input.add(new PhysicalChunkPosition(i, 0));
        var frame = SimulationOrigin.zero(SPACE);
        assertEquals(SnapshotWindow.MAX_COLUMNS, new SnapshotWindow(frame, input).columns().size());
        input.add(new PhysicalChunkPosition(SnapshotWindow.MAX_COLUMNS, 0));
        assertThrows(IllegalArgumentException.class, () -> new SnapshotWindow(frame, input));
    }

    @Test void logicalMembershipUsesSignedBlockFloorsWithoutNarrowing() {
        var frame = new SimulationOrigin(SPACE, BigInteger.TEN.pow(90), BigInteger.TEN.pow(90).negate());
        var window = new SnapshotWindow(frame, List.of(new PhysicalChunkPosition(-1, 0)));
        assertTrue(window.contains(frame.toLogical(new PhysicalPosition(-0.25, 70, 15.999))));
        assertFalse(window.contains(frame.toLogical(new PhysicalPosition(0, 70, 15.999))));
        assertFalse(window.contains(frame.toLogical(new PhysicalPosition(-0.25, 70, 16))));
        assertEquals(frame.chunkKey(new PhysicalChunkPosition(-1, 0)), SnapshotWindow.logicalChunk(
                frame.toLogical(new PhysicalPosition(-0.25, 70, 0))));
    }
}
