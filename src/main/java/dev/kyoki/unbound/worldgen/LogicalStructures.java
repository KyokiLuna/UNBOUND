package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GridMath;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import java.math.BigInteger;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;

/** Exact logical spacing cells. Physical frames only project the selected candidate back to vanilla. */
public final class LogicalStructures {
    private static final BigInteger CHUNKS_PER_SECTOR = BigInteger.valueOf(LogicalAxis.SECTOR_BLOCKS / 16);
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
        BigInteger originX = context.frame().origin().sectorX().multiply(CHUNKS_PER_SECTOR);
        BigInteger originZ = context.frame().origin().sectorZ().multiply(CHUNKS_PER_SECTOR);
        BigInteger chunkX = originX.add(BigInteger.valueOf(physicalChunkX));
        BigInteger chunkZ = originZ.add(BigInteger.valueOf(physicalChunkZ));
        int spacing = placement.getSpacing();
        BigInteger regionX = GridMath.split(chunkX, spacing).index().multiply(BigInteger.valueOf(spacing));
        BigInteger regionZ = GridMath.split(chunkZ, spacing).index().multiply(BigInteger.valueOf(spacing));
        // This difference is a bounded neighbourhood of the requested physical chunk, not a narrowed logical coordinate.
        int physicalRegionX = regionX.subtract(originX).multiply(BigInteger.valueOf(16)).intValueExact();
        int physicalRegionZ = regionZ.subtract(originZ).multiply(BigInteger.valueOf(16)).intValueExact();
        Random random = Random.create(context.columnSeed(worldSeed, 0x535452554354L ^ salt, physicalRegionX, physicalRegionZ));
        int bound = spacing - placement.getSeparation();
        int dx = placement.getSpreadType().get(random, bound);
        int dz = placement.getSpreadType().get(random, bound);
        LogicalChunkKey logical = new LogicalChunkKey(context.frame().space(), regionX.add(BigInteger.valueOf(dx)), regionZ.add(BigInteger.valueOf(dz)));
        var physical = context.frame().origin().physicalChunk(logical);
        return new ChunkPos(physical.x(), physical.z());
    }
}
