package dev.kyoki.unbound.worldgen;

import net.minecraft.world.StructureWorldAccess;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeCoords;
import net.minecraft.world.chunk.Chunk;

/** Biome enumeration and native biome access may read these terrain-free native-band palettes. */
public interface FeatureBiomeView {
    Chunk featureBiomes(int x, int z);

    static Chunk lookup(StructureWorldAccess world, int x, int z) {
        return world instanceof FeatureBiomeView view ? view.featureBiomes(x, z) : world.getChunk(x, z);
    }

    /** WorldView's exact biome-only lookup, preserving its noncreating outside-region fallback. */
    static RegistryEntry<Biome> biomeForNoiseGen(StructureWorldAccess world, int x, int y, int z) {
        int cx = BiomeCoords.toChunk(x), cz = BiomeCoords.toChunk(z);
        return world.isChunkLoaded(cx, cz) ? lookup(world, cx, cz).getBiomeForNoiseGen(x, y, z)
                : world.getGeneratorStoredBiome(x, y, z);
    }
}
