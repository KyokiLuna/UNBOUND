package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChunkFrameShiftTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final SimulationOrigin ZERO = SimulationOrigin.zero(SPACE);

    @Test void chunkAndBlockTranslationsPreserveLogicalIdentityAtNegativeBoundaries() {
        var target = ZERO.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        for (int chunk : new int[]{-FrameConstants.SECTOR_CHUNKS - 1, -FrameConstants.SECTOR_CHUNKS, -1, 0, FrameConstants.SECTOR_CHUNKS - 1, FrameConstants.SECTOR_CHUNKS}) {
            var sourceChunk = new PhysicalChunkPosition(chunk, -chunk - 1);
            var key = ZERO.chunkKey(sourceChunk);
            var shift = new ChunkFrameShift(ZERO, target, key);
            assertEquals(sourceChunk, shift.sourceChunk());
            assertEquals(new PhysicalChunkPosition(chunk - FrameConstants.SECTOR_CHUNKS, -chunk - 1 + FrameConstants.SECTOR_CHUNKS), shift.targetChunk());
            assertEquals(-FrameConstants.SECTOR_BLOCKS, shift.deltaX());
            assertEquals(FrameConstants.SECTOR_BLOCKS, shift.deltaZ());
            assertEquals(key, target.chunkKey(shift.targetChunk()));
            for (int local : new int[]{0, 15}) {
                int x = sourceChunk.x() * 16 + local;
                int z = sourceChunk.z() * 16 + local;
                assertEquals(ZERO.blockKey(x, -64, z),
                        target.blockKey(shift.translateBlockX(x), -64, shift.translateBlockZ(z)));
            }
        }
    }

    @Test void identityShiftRetainsCoordinatesAndExactPositionAuthority() {
        var key = ZERO.chunkKey(new PhysicalChunkPosition(-1, 0));
        var shift = new ChunkFrameShift(ZERO, ZERO, key);
        assertEquals(0, shift.deltaX());
        assertEquals(0, shift.deltaZ());
        assertEquals(-1, shift.translateBlockX(-1));
        var position = new PhysicalPosition(-Double.MIN_VALUE, 73.5, .1);
        var projection = shift.project(position);
        assertEquals(position, projection.physical());
        assertEquals(ZERO.toLogical(position), projection.logical());
    }

    @Test void fractionalAuthoritySurvivesRoundedProjectionAndReturn() {
        var target = ZERO.shifted(FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS);
        for (double coordinate : new double[]{.1, -.1, Double.MIN_VALUE, -Double.MIN_VALUE}) {
            var physical = new PhysicalPosition(coordinate, 64.125, coordinate);
            var key = ZERO.chunkKey(new PhysicalChunkPosition(coordinate < 0 ? -1 : 0, coordinate < 0 ? -1 : 0));
            var forward = new ChunkFrameShift(ZERO, target, key).project(physical);
            assertEquals(ZERO.toLogical(physical), forward.logical());
            assertNotEquals(forward.logical(), target.toLogical(forward.physical()));
            var returned = new ChunkFrameShift(target, ZERO, key).project(forward.logical());
            assertEquals(physical, returned.physical());
            assertEquals(forward.logical(), returned.logical());
        }
    }

    @Test void random512BitOriginsRetainChunkBlockAndPositionIdentity() {
        var random = new Random(0x4652414d4553L);
        for (int i = 0; i < 1000; i++) {
            var source = new SimulationOrigin(SPACE, new BigInteger(512, random).negate(), new BigInteger(512, random));
            int sectorDeltaX = random.nextInt(7) - 3;
            int sectorDeltaZ = random.nextInt(7) - 3;
            var target = source.shifted(sectorDeltaX * FrameConstants.SECTOR_BLOCKS, sectorDeltaZ * FrameConstants.SECTOR_BLOCKS);
            var sourceChunk = new PhysicalChunkPosition(random.nextInt(4096) - 2048, random.nextInt(4096) - 2048);
            var key = source.chunkKey(sourceChunk);
            var shift = new ChunkFrameShift(source, target, key);
            assertEquals(key, target.chunkKey(shift.targetChunk()));
            assertEquals(-sectorDeltaX * FrameConstants.SECTOR_BLOCKS, shift.deltaX());
            assertEquals(-sectorDeltaZ * FrameConstants.SECTOR_BLOCKS, shift.deltaZ());
            int x = sourceChunk.x() * 16 + random.nextInt(16);
            int z = sourceChunk.z() * 16 + random.nextInt(16);
            assertEquals(source.blockKey(x, 71, z), target.blockKey(shift.translateBlockX(x), 71, shift.translateBlockZ(z)));
            var physical = new PhysicalPosition(x + .125, 71.25, z + .75);
            var projected = shift.project(physical);
            assertEquals(source.toLogical(physical), projected.logical());
            assertEquals(projected.logical(), target.toLogical(projected.physical()));
            assertEquals(physical, new ChunkFrameShift(target, source, key).project(projected.logical()).physical());
        }
    }

    @Test void wrongSpacesAndInaccessibleLogicalChunksFailBeforeNarrowing() {
        var other = SimulationOrigin.zero(new SpaceId("example:moon"));
        var key = ZERO.chunkKey(new PhysicalChunkPosition(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ChunkFrameShift(ZERO, other, key));
        assertThrows(IllegalArgumentException.class, () -> new ChunkFrameShift(ZERO, ZERO, other.chunkKey(new PhysicalChunkPosition(0, 0))));
        var distant = new LogicalChunkKey(SPACE, BigInteger.ONE.shiftLeft(512), BigInteger.ZERO);
        assertThrows(IllegalArgumentException.class, () -> new ChunkFrameShift(ZERO, ZERO, distant));
        assertThrows(IllegalArgumentException.class, () -> new ChunkFrameShift(ZERO, ZERO.shifted(29_999_104, 0),
                ZERO.chunkKey(new PhysicalChunkPosition(-PhysicalChunkPosition.LIMIT, 0))));
    }

    @Test void blockAndPositionProjectionRefuseOutsideEitherWindow() {
        var key = ZERO.chunkKey(new PhysicalChunkPosition(0, 0));
        var shift = new ChunkFrameShift(ZERO, ZERO.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS), key);
        assertThrows(IllegalArgumentException.class, () -> shift.translateBlockX(Integer.MIN_VALUE));
        assertThrows(IllegalArgumentException.class, () -> shift.translateBlockZ(Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> shift.translateBlockX(-30_000_000));
        assertThrows(IllegalArgumentException.class, () -> shift.translateBlockZ(29_999_999));
        assertThrows(IllegalArgumentException.class, () -> shift.project(new PhysicalPosition(-29_999_999, 64, 0)));
        var outsideSource = ZERO.toLogical(new PhysicalPosition(-29_999_999, 64, 0));
        var reverse = new ChunkFrameShift(shift.target(), shift.source(), key);
        assertThrows(IllegalArgumentException.class, () -> reverse.project(outsideSource));
    }
}
