package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GenerationChunkGeometry;
import dev.kyoki.unbound.spatial.GenerationChunkPosition;
import dev.kyoki.unbound.spatial.GenerationStructureCell;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.gen.chunk.placement.SpreadType;
import org.junit.jupiter.api.Test;

class GenerationHaloTest {
    @Test void aFiniteSampleOutsideTheLiveWindowCannotBecomeALivePhysicalAddress() {
        SpaceId space = new SpaceId("unbound:the_nether");
        var origin = SimulationOrigin.zero(space);
        var cell = GenerationStructureCell.containing(origin, PhysicalChunkPosition.LIMIT - 1, 0, 27);
        var sample = cell.samplingCandidate(26, 0);
        assertTrue(sample.x() >= PhysicalChunkPosition.LIMIT, "the candidate really crosses the engine boundary");
        assertThrows(IllegalArgumentException.class, () -> cell.candidate(26, 0));
        assertThrows(IllegalArgumentException.class, () -> origin.physicalChunk(sample.logical(origin)));
    }

    @Test void privateSourceHeadersCanSampleStructureCellsAcrossBothPhysicalEdges() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        SpaceId space = new SpaceId("unbound:the_nether");
        BigInteger huge = BigInteger.TEN.pow(100);
        var frame = new SimulationOrigin(space, huge, huge.negate());
        var context = generator.context(new FrameState(frame, BigInteger.ZERO));
        var placement = new RandomSpreadStructurePlacement(4096, 0, SpreadType.LINEAR, 987654);
        for (int sign : new int[]{-1, 1}) {
            int x = sign * (PhysicalChunkPosition.LIMIT + 1), z = -x;
            var first = LogicalStructures.start(context, generator.worldSeed(), placement, x, z, 987654);
            var shiftedFrame = new SimulationOrigin(space, frame.sectorX().add(BigInteger.valueOf(sign)), frame.sectorZ().subtract(BigInteger.valueOf(sign)));
            var shifted = generator.context(new FrameState(shiftedFrame, BigInteger.ZERO));
            var second = LogicalStructures.start(shifted, generator.worldSeed(), placement,
                    x - sign * FrameConstants.SECTOR_CHUNKS, z + sign * FrameConstants.SECTOR_CHUNKS, 987654);
            assertEquals(first.x - sign * FrameConstants.SECTOR_CHUNKS, second.x);
            assertEquals(first.z + sign * FrameConstants.SECTOR_CHUNKS, second.z);
            assertTrue(Math.abs(first.x) < PhysicalChunkPosition.LIMIT + 4096 + GenerationChunkPosition.QUERY_HALO_CHUNKS);
            assertTrue(Math.abs(first.z) < PhysicalChunkPosition.LIMIT + 4096 + GenerationChunkPosition.QUERY_HALO_CHUNKS);
            var logical = GenerationChunkGeometry.logical(frame, space, x, z);
            assertEquals(huge.multiply(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS)).add(BigInteger.valueOf(x)), logical.x().toBigIntegerExact());
            // Native metadata may traverse the entire finite dependency chain beyond a live edge.
            int deep = sign * (PhysicalChunkPosition.LIMIT + GenerationChunkPosition.QUERY_HALO_CHUNKS - 1);
            assertDoesNotThrow(() -> LogicalStructures.start(context, generator.worldSeed(), placement, deep, -deep, 987654));
        }
    }

    @Test void generationSamplingDoesNotRelaxLivePhysicalPositionBounds() {
        assertThrows(IllegalArgumentException.class, () -> new PhysicalChunkPosition(PhysicalChunkPosition.LIMIT, 0));
        assertThrows(IllegalArgumentException.class, () -> new PhysicalChunkPosition(-PhysicalChunkPosition.LIMIT - 1, 0));
        var generator = DimensionGenerationProfileTest.generator("nether");
        var context = generator.context(FrameState.zero(new SpaceId("unbound:the_nether")));
        var placement = new RandomSpreadStructurePlacement(27, 4, SpreadType.LINEAR, 3);
        assertThrows(IllegalArgumentException.class, () -> LogicalStructures.start(context, 1, placement,
                PhysicalChunkPosition.LIMIT + GenerationChunkPosition.QUERY_HALO_CHUNKS, 0, 3));
    }
}
