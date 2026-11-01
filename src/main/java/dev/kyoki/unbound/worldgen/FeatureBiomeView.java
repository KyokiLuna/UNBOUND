package dev.kyoki.unbound.worldgen;

import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;

/** Only ChunkGenerator's biome-enumeration prepass may request this terrain-free native-band view. */
public interface FeatureBiomeView {
    Chunk featureBiomes(int x, int z);

    static Chunk lookup(StructureWorldAccess world, int x, int z) {
        return world instanceof FeatureBiomeView view ? view.featureBiomes(x, z) : world.getChunk(x, z);
    }
}
