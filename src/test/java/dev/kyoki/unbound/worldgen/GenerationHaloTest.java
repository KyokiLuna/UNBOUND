package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GenerationChunkGeometry;
import dev.kyoki.unbound.spatial.GenerationChunkPosition;
import dev.kyoki.unbound.spatial.GenerationStructureCell;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.gen.chunk.placement.SpreadType;
import org.junit.jupiter.api.Test;

class GenerationHaloTest {
    @Test void registeredSpreadStartsRetainIndependentCellsAndTranslatedCandidates() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var sets = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE_SET);
        var placements = sets.streamEntries().map(e -> e.value().placement())
                .filter(RandomSpreadStructurePlacement.class::isInstance)
                .map(RandomSpreadStructurePlacement.class::cast).toList();
        assertFalse(placements.isEmpty());
        var p = ExactInteger.parse("10^(10^100)");
        int compared = 0;
        for (int sign : new int[]{-1, 1}) {
            var n = sign < 0 ? p.negate() : p;
            var origin = new SimulationOrigin(new SpaceId("unbound:overworld"), n, n.negate().add(ExactInteger.ONE));
            var frame = generator.context(new FrameState(origin, ExactInteger.ZERO));
            var translated = origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
            var moved = generator.context(new FrameState(translated, ExactInteger.ZERO, 1));
            for (var placement : placements) {
                int width = placement.getSpacing();
                int salt = ((StructurePlacementBridge)placement).unbound$salt();
                var size = BigInteger.valueOf(width);
                var phase = BigInteger.TEN.modPow(BigInteger.TEN.pow(100), size).multiply(BigInteger.valueOf(sign));
                int x0 = -phase.shiftLeft(13).mod(size).intValueExact();
                int z0 = -BigInteger.ONE.subtract(phase).shiftLeft(13).mod(size).intValueExact();
                for (int i : new int[]{-1, 0, 1, width - 1, width, width - 1, 0, -1}) {
                    int x = x0 + i, z = z0 - i;
                    int bx = x0 + Math.floorDiv(i, width) * width, bz = z0 + Math.floorDiv(-i, width) * width;
                    for (long seed : new long[]{-113, 17, -113}) {
                        var expected = draw(frame, seed, salt, placement, bx, bz);
                        assertEquals(expected, frame.call(() -> placement.getStartChunk(seed, x, z)));
                        assertEquals(new ChunkPos(expected.x - 8192, expected.z + 8192),
                                moved.call(() -> placement.getStartChunk(seed, x - 8192, z + 8192)));
                        compared += 2;
                    }
                }
            }
        }
        System.out.println("UNBOUND_SPREAD_REGISTRY placements=" + placements.size() + " candidates=" + compared);
        assertNull(GenerationContext.current());
    }

    private static ChunkPos draw(GenerationContext context, long seed, int salt, RandomSpreadStructurePlacement placement,
                                 int bx, int bz) {
        var random = Random.create(context.columnSeed(seed, 0x535452554354L ^ salt, bx * 16, bz * 16));
        int bound = placement.getSpacing() - placement.getSeparation();
        return new ChunkPos(bx + placement.getSpreadType().get(random, bound), bz + placement.getSpreadType().get(random, bound));
    }

    @Test void repeatedQueriesCannotSkipBoundsOrAssumeModdedGettersArePure() {
        var frame = DimensionGenerationProfileTest.generator("end").context(FrameState.zero(new SpaceId("unbound:the_end")));
        int edge = PhysicalChunkPosition.LIMIT + GenerationChunkPosition.QUERY_HALO_CHUNKS;
        for (int spacing : new int[]{1, 4096}) {
            var placement = new RandomSpreadStructurePlacement(spacing, 0, SpreadType.LINEAR, 7);
            frame.run(() -> {
                placement.getStartChunk(91, edge - 1, 0);
                assertThrows(IllegalArgumentException.class, () -> placement.getStartChunk(91, edge, 0));
            });
        }
        var custom = new RandomSpreadStructurePlacement(17, 4, SpreadType.LINEAR, 7) {
            int reads;
            @Override public SpreadType getSpreadType() { reads++; return super.getSpreadType(); }
        };
        frame.run(() -> {
            for (int i = 0; i < 32; i++) custom.getStartChunk(91, 0, 0);
        });
        assertEquals(64, custom.reads);
        for (int salt : new int[]{7, 71, 7}) for (var spread : SpreadType.values())
            for (int separation : new int[]{4, 8, 4}) {
                var placement = new RandomSpreadStructurePlacement(17, separation, spread, salt);
                var expected = draw(frame, 91, salt, placement, -17, 0);
                assertEquals(expected, frame.call(() -> placement.getStartChunk(91, -1, 1)));
            }
    }

    @Test void nativeSpreadScansKeepTheirOrderedStartsWithoutPerChunkSeeding() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var p = ExactInteger.parse("10^(10^100)");
        var frame = new SimulationOrigin(new SpaceId("unbound:overworld"), p, p.negate());
        var context = generator.context(new FrameState(frame, ExactInteger.ZERO));
        var placements = new RandomSpreadStructurePlacement[]{
                new RandomSpreadStructurePlacement(34, 8, SpreadType.LINEAR, 10387312),
                new RandomSpreadStructurePlacement(20, 11, SpreadType.TRIANGULAR, 10387313),
                new RandomSpreadStructurePlacement(27, 4, SpreadType.LINEAR, 30084232),
                new RandomSpreadStructurePlacement(1, 0, SpreadType.LINEAR, 0)};
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        context.run(() -> {
            for (int pass = 0; pass < 3; pass++) {
                long sum = 1, start = System.nanoTime(), before = bean.getCurrentThreadAllocatedBytes();
                for (int z = -32; z < 32; z++) for (int x = -32; x < 32; x++)
                    for (var placement : placements) {
                        var pos = placement.getStartChunk(71L, x, z);
                        sum = 31 * sum + pos.x;
                        sum = 31 * sum + pos.z;
                    }
                long bytes = bean.getCurrentThreadAllocatedBytes() - before;
                System.out.println("UNBOUND_SPREAD_SCAN hash=" + sum + " bytes=" + bytes + " nanos=" + (System.nanoTime() - start));
                assertEquals(-1434464683123899904L, sum, "ordered vanilla hook results at feded8c");
                if (pass == 2) assertTrue(bytes < 16384L * 128, "native spread scan allocated " + bytes);
            }
        });
    }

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
