package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationStructureCell;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;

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
        var cell = GenerationStructureCell.containing(context.frame().origin(), physicalChunkX, physicalChunkZ, placement.getSpacing());
        Random random = Random.create(context.columnSeed(worldSeed, 0x535452554354L ^ salt, cell.physicalBlockX(), cell.physicalBlockZ()));
        int bound = placement.getSpacing() - placement.getSeparation();
        int dx = placement.getSpreadType().get(random, bound);
        int dz = placement.getSpreadType().get(random, bound);
        var physical = cell.samplingCandidate(dx, dz);
        return new ChunkPos(physical.x(), physical.z());
    }
}
