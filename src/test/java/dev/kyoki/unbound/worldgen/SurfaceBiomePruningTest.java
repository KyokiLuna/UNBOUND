package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.Random;
import java.util.Set;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class SurfaceBiomePruningTest {
    @Test void conservativeTemplePruningNeverRejectsAnActualValidBiomeAtAnySampledHeight() {
        var sampling = new WorldgenSampling(0x57_2c7_4eL);
        var wanted = Set.of(BiomeKeys.DESERT, BiomeKeys.JUNGLE, BiomeKeys.BAMBOO_JUNGLE);
        var pruning = new SurfaceBiomePruning(sampling, biome -> wanted.contains(biome.getKey().orElseThrow()));
        Random random = new Random(0x5a_4e1eL);
        int valid = 0, rejected = 0;
        for (BigInteger tile : new BigInteger[]{BigInteger.ZERO, BigInteger.TEN.pow(12)}) {
            var context = sampling.logical.context(WorldgenSampling.tileFrame(tile, tile.negate()));
            var noise = sampling.logical.noise(context);
            for (int sample = 0; sample < 2500; sample++) {
                var chunk = new ChunkPos(random.nextInt(WorldgenSampling.TILE / 16), random.nextInt(WorldgenSampling.TILE / 16));
                boolean possible = pruning.mayContain(context, noise, chunk);
                if (!possible) rejected++;
                for (int y = -64; y <= 320; y += 32) {
                    int height = y;
                    var biome = context.call(() -> sampling.biomes.getBiome(chunk.getCenterX() >> 2, height >> 2,
                            chunk.getCenterZ() >> 2, noise.getMultiNoiseSampler()));
                    if (wanted.contains(biome.getKey().orElseThrow())) {
                        valid++;
                        assertTrue(possible, "a real valid surface biome was pruned at Y=" + y);
                    }
                }
            }
        }
        assertTrue(valid > 0, "fixture must exercise real temple biomes");
        assertTrue(rejected > 0, "fixture must exercise real pruning");
    }
}
