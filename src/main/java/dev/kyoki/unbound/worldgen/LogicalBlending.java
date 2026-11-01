package dev.kyoki.unbound.worldgen;

import net.minecraft.world.ChunkRegion;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Avoids legacy-region IO only when both projected native stages ignore the supplied Blender. */
public final class LogicalBlending {
    private LogicalBlending() { }

    public static Blender forStage(ChunkRegion region, ChunkGenerator generator, Chunk target) {
        if (generator instanceof LogicalChunkGenerator logical && logical.projectedBiomes(logical.capture(), target))
            return Blender.getNoBlending();
        return Blender.getBlender(region);
    }

    public static void carvingMasks(StructureWorldAccess region, ChunkGenerator generator, ProtoChunk target) {
        if (generator instanceof LogicalChunkGenerator logical && logical.projectedBiomes(logical.capture(), target)) return;
        Blender.createCarvingMasks(region, target);
    }
}
