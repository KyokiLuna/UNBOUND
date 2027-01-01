package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationChunkPosition;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.gen.chunk.placement.SpreadType;

/** Exact logical spacing cells. Physical frames only project the selected candidate back to vanilla. */
public final class LogicalStructures {
    private LogicalStructures() { }

    public static boolean frequency(GenerationContext context, long seed, int salt, int chunkX, int chunkZ, float frequency) {
        return Random.create(context.columnSeed(seed, 0x4652455155454e43L ^ salt, Math.multiplyExact(chunkX, 16), Math.multiplyExact(chunkZ, 16))).nextFloat() < frequency;
    }

    /** The live placement hooks and distribution checks share candidate selection and frequency. */
    public static boolean shouldGenerate(GenerationContext context, RandomSpreadStructurePlacement placement, long seed, int salt, float frequency, int chunkX, int chunkZ) {
        ChunkPos candidate = start(context, seed, placement, chunkX, chunkZ, salt);
        return candidate.x == chunkX && candidate.z == chunkZ && (frequency >= 1 || frequency(context, seed, salt, chunkX, chunkZ, frequency));
    }

    public static ChunkPos start(GenerationContext context, long worldSeed, RandomSpreadStructurePlacement placement, int physicalChunkX, int physicalChunkZ, int salt) {
        // Only the stock placement has immutable parameters and pure spread draws.
        // Keep the original getter order and call count for modded subclasses.
        if (placement.getClass() == RandomSpreadStructurePlacement.class) {
            GenerationChunkPosition.checkQuery(physicalChunkX, physicalChunkZ);
            if (placement.getSpacing() == 1 && placement.getSeparation() == 0)
                return new ChunkPos(physicalChunkX, physicalChunkZ);
            return context.structureStarts().select(context, worldSeed, placement, physicalChunkX, physicalChunkZ, salt);
        }
        var cell = context.structureGrid().containing(physicalChunkX, physicalChunkZ, placement.getSpacing());
        Random random = Random.create(context.columnSeed(worldSeed, 0x535452554354L ^ salt, cell.physicalBlockX(), cell.physicalBlockZ()));
        int bound = placement.getSpacing() - placement.getSeparation();
        int dx = placement.getSpreadType().get(random, bound);
        int dz = placement.getSpreadType().get(random, bound);
        var physical = cell.samplingCandidate(dx, dz);
        return new ChunkPos(physical.x(), physical.z());
    }

    /** One bounded table per captured frame. Only immutable vanilla candidates are shared. */
    static final class Starts {
        private record Entry(long seed, int salt, int spacing, int separation, SpreadType spread,
                             int minX, int minZ, ChunkPos candidate) { }
        private final AtomicReferenceArray<Entry> entries = new AtomicReferenceArray<>(64);

        private ChunkPos select(GenerationContext context, long seed, RandomSpreadStructurePlacement placement,
                                int x, int z, int salt) {
            int spacing = placement.getSpacing(), separation = placement.getSeparation();
            SpreadType spread = placement.getSpreadType();
            int slot = (salt ^ (salt >>> 16) ^ spacing) & (entries.length() - 1);
            var entry = entries.get(slot);
            if (entry != null && entry.seed == seed && entry.salt == salt && entry.spacing == spacing
                    && entry.separation == separation && entry.spread == spread
                    && x >= entry.minX && x < entry.minX + spacing && z >= entry.minZ && z < entry.minZ + spacing)
                return entry.candidate;

            var cell = context.structureGrid().containing(x, z, spacing);
            int bound = spacing - separation;
            var random = Random.create(context.columnSeed(seed, 0x535452554354L ^ salt, cell.physicalBlockX(), cell.physicalBlockZ()));
            var selected = cell.samplingCandidate(spread.get(random, bound), spread.get(random, bound));
            var candidate = new ChunkPos(selected.x(), selected.z());
            entries.set(slot, new Entry(seed, salt, spacing, separation, spread,
                    cell.physicalBlockX() / 16, cell.physicalBlockZ() / 16, candidate));
            return candidate;
        }
    }
}
