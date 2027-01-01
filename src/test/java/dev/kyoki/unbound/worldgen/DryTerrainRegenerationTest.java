package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.SpawnSettings;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import org.junit.jupiter.api.Test;

class DryTerrainRegenerationTest {
    private final WorldgenSampling sample = new WorldgenSampling(51);
    private final RegistryEntry<Biome> plains = sample.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
    private final RegistryEntry<Biome> empty = RegistryEntry.of(new Biome.Builder().temperature(.5f).downfall(.4f)
            .effects(plains.value().getEffects()).spawnSettings(SpawnSettings.INSTANCE)
            .generationSettings(new GenerationSettings.Builder().build()).build());

    private LogicalChunkGenerator dry(RegistryEntry<Biome> biome, boolean mobs, boolean aquifers, boolean veins) {
        var s = sample.settings.value();
        var settings = new ChunkGeneratorSettings(s.generationShapeConfig(), Blocks.STONE.getDefaultState(),
                Blocks.AIR.getDefaultState(), s.noiseRouter(), s.surfaceRule(), s.spawnTarget(), -64,
                !mobs, aquifers, veins, s.usesLegacyRandom());
        return new LogicalChunkGenerator(new FixedBiomeSource(biome), RegistryEntry.of(settings), new Identifier("example", "dry"));
    }

    @Test void requiresCompleteUnextendedNativeBand() {
        var generator = dry(empty, false, false, false);
        assertTrue(generator.dryNativeBand(WorldgenSampling.HEIGHT));
        assertFalse(generator.dryNativeBand(HeightLimitView.create(0, 384)));
        assertFalse(generator.dryNativeBand(HeightLimitView.create(-64, 400)));
        assertFalse(sample.logical.dryNativeBand(WorldgenSampling.HEIGHT));
    }

    @Test void decoratedCarvedOrPopulatedSourcesStillPersist() {
        assertFalse(dry(plains, false, false, false).dryNativeBand(WorldgenSampling.HEIGHT));
        assertFalse(dry(empty, true, false, false).dryNativeBand(WorldgenSampling.HEIGHT));
        assertFalse(dry(empty, false, true, false).dryNativeBand(WorldgenSampling.HEIGHT));
        assertFalse(dry(empty, false, false, true).dryNativeBand(WorldgenSampling.HEIGHT));
    }
}
