package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SavedChunkFrameTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");

    @Test void legacyZeroAndSignedBoundariesResolveTheSavedFrame() {
        var zero = SimulationOrigin.zero(SPACE);
        for (int x : new int[]{-513, -512, -1, 0, 511, 512}) {
            var physical = new PhysicalChunkPosition(x, -x - 1);
            assertEquals(zero, SimulationOrigin.fromChunkAddress(zero.chunkKey(physical), physical));
        }
    }

    @Test void theSameLogicalChunkCanHaveSeveralAuthenticatedSavedFrames() {
        var zero = SimulationOrigin.zero(SPACE);
        var key = zero.chunkKey(new PhysicalChunkPosition(-1, 511));
        for (int x : new int[]{-3, -1, 0, 1, 3}) {
            for (int z : new int[]{-3, -1, 0, 1, 3}) {
                var frame = zero.shifted(x * LogicalAxis.SECTOR_BLOCKS, z * LogicalAxis.SECTOR_BLOCKS);
                assertEquals(frame, SimulationOrigin.fromChunkAddress(key, frame.physicalChunk(key)));
            }
        }
    }

    @Test void hugeSavedOriginsAreNeverNarrowed() {
        var huge = BigInteger.ONE.shiftLeft(100_000);
        var frame = new SimulationOrigin(SPACE, huge.negate().subtract(BigInteger.ONE), huge.add(BigInteger.ONE));
        var physical = new PhysicalChunkPosition(-513, 512);
        assertEquals(frame, SimulationOrigin.fromChunkAddress(frame.chunkKey(physical), physical));
    }

    @Test void inconsistentHorizontalAddressesRefuseInsteadOfGuessing() {
        var pos = new PhysicalChunkPosition(-1, 0);
        var good = SimulationOrigin.zero(SPACE).chunkKey(pos);
        assertThrows(IllegalArgumentException.class, () -> SimulationOrigin.fromChunkAddress(
                new LogicalChunkKey(SPACE, good.x().add(BigInteger.ONE), good.z()), pos));
        assertThrows(IllegalArgumentException.class, () -> SimulationOrigin.fromChunkAddress(
                new LogicalChunkKey(SPACE, good.x(), good.z().subtract(BigInteger.ONE)), pos));
        assertThrows(NullPointerException.class, () -> SimulationOrigin.fromChunkAddress(null, pos));
        assertThrows(NullPointerException.class, () -> SimulationOrigin.fromChunkAddress(good, null));
    }

    @Test void physicalEnvelopeExtremesAndModdedSpacesRemainExact() {
        var frame = new SimulationOrigin(new SpaceId("example:deep_space"), BigInteger.valueOf(-17), BigInteger.valueOf(31));
        var min = -PhysicalChunkPosition.LIMIT;
        var max = PhysicalChunkPosition.LIMIT - 1;
        for (var physical : new PhysicalChunkPosition[]{new PhysicalChunkPosition(min, max), new PhysicalChunkPosition(max, min)}) {
            assertEquals(frame, SimulationOrigin.fromChunkAddress(frame.chunkKey(physical), physical));
        }
    }

    @Test void independentRandom512BitFramesAndOffsetsRoundTrip() {
        var random = new Random(0x5341564544465241L);
        for (int i = 0; i < 1000; i++) {
            var frame = new SimulationOrigin(SPACE, new BigInteger(512, random).subtract(BigInteger.ONE.shiftLeft(511)),
                    new BigInteger(512, random).subtract(BigInteger.ONE.shiftLeft(511)));
            var physical = new PhysicalChunkPosition(random.nextInt(PhysicalChunkPosition.LIMIT * 2) - PhysicalChunkPosition.LIMIT,
                    random.nextInt(PhysicalChunkPosition.LIMIT * 2) - PhysicalChunkPosition.LIMIT);
            assertEquals(frame, SimulationOrigin.fromChunkAddress(frame.chunkKey(physical), physical));
        }
    }
}
