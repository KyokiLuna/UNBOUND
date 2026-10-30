package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChunkCoordinatesTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final SimulationOrigin ZERO = SimulationOrigin.zero(SPACE);

    @Test void negativeChunkAndRegionEdgesUseFloorDivision() {
        for (long block : new long[]{-FrameConstants.SECTOR_BLOCKS - 1, -FrameConstants.SECTOR_BLOCKS, -8193, -8192, -513, -512, -17, -16, -1, 0, 15, 16, 511, 512, 8191, 8192, FrameConstants.SECTOR_BLOCKS - 1, FrameConstants.SECTOR_BLOCKS}) {
            var key = LogicalChunkKey.containing(new LogicalBlockKey(SPACE, BigInteger.valueOf(block), 64, BigInteger.valueOf(block)));
            assertEquals(BigInteger.valueOf(Math.floorDiv(block, 16)), key.x().toBigIntegerExact());
            var region = key.regionAddress();
            assertEquals(BigInteger.valueOf(Math.floorDiv(block, 512)), region.region().x().toBigIntegerExact());
            assertEquals(Math.floorMod(Math.floorDiv(block, 16), 32), region.localX());
            assertEquals(key, region.region().chunk(region.localX(), region.localZ()));
            assertEquals(BigInteger.valueOf(block), key.block(Math.floorMod(block, 16), 64, Math.floorMod(block, 16)).x().toBigIntegerExact());
        }
    }
    @Test void overlappingFramesRetainTheSameChunkAndRegionIdentity() {
        var before = new SimulationOrigin(SPACE, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var after = before.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var key = before.chunkKey(new PhysicalChunkPosition(FrameConstants.SECTOR_CHUNKS, -FrameConstants.SECTOR_CHUNKS - 1));
        assertEquals(key, after.chunkKey(new PhysicalChunkPosition(0, -1)));
        assertEquals(new PhysicalChunkPosition(0, -1), after.physicalChunk(key));
        assertNotEquals(before.chunkKey(new PhysicalChunkPosition(0, 0)), after.chunkKey(new PhysicalChunkPosition(0, 0)));
    }
    @Test void randomizedChunkRegionAndBlockRoundTripsAtHugeOrigins() {
        var random = new Random(0x4348554e4bL);
        for (int i = 0; i < 3000; i++) {
            var origin = new SimulationOrigin(SPACE, new BigInteger(512, random).negate(), new BigInteger(512, random));
            var physical = new PhysicalChunkPosition(random.nextInt(50000) - 25000, random.nextInt(50000) - 25000);
            var key = origin.chunkKey(physical);
            assertEquals(physical, origin.physicalChunk(key));
            var region = key.regionAddress();
            assertEquals(key, region.region().chunk(region.localX(), region.localZ()));
            assertEquals(key, LogicalChunkKey.containing(key.block(15, -64, 0)));
        }
    }
    @Test void wrongSpaceAndDistantChunksAreRejectedBeforeNarrowing() {
        assertThrows(IllegalArgumentException.class, () -> ZERO.physicalChunk(new LogicalChunkKey(SPACE, BigInteger.TEN.pow(100), BigInteger.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> ZERO.physicalChunk(new LogicalChunkKey(new SpaceId("example:moon"), BigInteger.ZERO, BigInteger.ZERO)));
        assertNotEquals(ZERO.chunkKey(new PhysicalChunkPosition(0, 0)), SimulationOrigin.zero(new SpaceId("example:moon")).chunkKey(new PhysicalChunkPosition(0, 0)));
    }
    @Test void rejectsInvalidLocalChunkAndRegionAddresses() {
        var chunk = ZERO.chunkKey(new PhysicalChunkPosition(0, 0));
        assertThrows(IllegalArgumentException.class, () -> chunk.block(16, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> chunk.block(0, 64, -1));
        assertThrows(IllegalArgumentException.class, () -> chunk.regionAddress().region().chunk(32, 0));
        assertThrows(IllegalArgumentException.class, () -> chunk.regionAddress().region().chunk(0, -1));
        assertThrows(IllegalArgumentException.class, () -> new LogicalChunkKey.RegionAddress(chunk.regionAddress().region(), 32, 0));
        assertThrows(IllegalArgumentException.class, () -> new LogicalChunkKey.RegionAddress(chunk.regionAddress().region(), 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new PhysicalChunkPosition(PhysicalChunkPosition.LIMIT, 0));
        assertThrows(IllegalArgumentException.class, () -> new PhysicalChunkPosition(-PhysicalChunkPosition.LIMIT - 1, 0));
        assertThrows(IllegalArgumentException.class, () -> GridMath.split(BigInteger.ZERO, 0));
    }
    @Test void vanillaSamplingAddressDependsOnLogicalLocationAndRejectsOverflow() {
        var after = ZERO.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        assertEquals(VanillaGenerationPosition.from(ZERO.blockKey(FrameConstants.SECTOR_BLOCKS + 1, 64, -FrameConstants.SECTOR_BLOCKS - 1)), VanillaGenerationPosition.from(after.blockKey(1, 64, -1)));
        assertThrows(IllegalArgumentException.class, () -> VanillaGenerationPosition.from(new LogicalBlockKey(SPACE, BigInteger.TEN.pow(100), 0, BigInteger.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> VanillaGenerationPosition.from(new LogicalBlockKey(SPACE, BigInteger.valueOf(30_000_000), 0, BigInteger.ZERO)));
    }
    @Test void finiteWindowEdgesRemainExact() {
        for (int x : new int[]{-PhysicalChunkPosition.LIMIT, PhysicalChunkPosition.LIMIT - 1}) {
            var position = new PhysicalChunkPosition(x, x);
            assertEquals(position, ZERO.physicalChunk(ZERO.chunkKey(position)));
        }
    }
}
