package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import net.minecraft.registry.Registry;
import net.minecraft.world.biome.Biome;

/** Private to one sequential sweep of nine owners in one captured band.
 * Only the pristine terrain sampler is shared. Each owner's writes remain private. */
final class OreBandGeometry {
    // The nine owners can each read a further chunk in any direction.
    private static final int RADIUS = 2;
    static final int GRID_WIDTH = (2 * RADIUS + 1) * 16 / VerticalTerrain.GRID_STEP + 1;
    private final GenerationContext context;
    private final Registry<Biome> biomes;
    private final int minX, minZ, bottom, top;
    private VerticalTerrainGeneration.OreGeometry shared;

    OreBandGeometry(GenerationContext context, Registry<Biome> biomes, int chunkX, int chunkZ, int bottom, int top) {
        this.context = context;
        this.biomes = biomes;
        minX = chunkX - RADIUS;
        minZ = chunkZ - RADIUS;
        this.bottom = bottom;
        this.top = top;
    }

    VerticalTerrainGeneration.OreGeometry column(int x, int z) {
        // Island shape tables belong to an individual chunk. Keep the original
        // sampler for them and for wider read-only queries such as biome jitter.
        if (x < minX || x > minX + 2 * RADIUS || z < minZ || z > minZ + 2 * RADIUS
                || shared == null && context.terrainWindow(bottom, top).skyIslands(top - 1))
            return new VerticalTerrainGeneration.OreGeometry(context, biomes, x << 4, bottom, z << 4, top);
        if (shared == null)
            shared = new VerticalTerrainGeneration.OreGeometry(context, biomes, minX << 4, bottom, minZ << 4, top, true);
        return shared;
    }
}
