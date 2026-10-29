package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.registry.BuiltinRegistries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;

/** Registry-backed vanilla baseline and the exact sampling kernel used by the live logical generator. */
final class WorldgenSampling {
    static final SpaceId SPACE = new SpaceId("unbound:overworld");
    static final int TILE = GenerationAtlas.TILE_BLOCKS;
    static final HeightLimitView HEIGHT = HeightLimitView.create(-64, 384);
    private static RegistryWrapper.WrapperLookup registries;
    final long seed;
    final RegistryWrapper.WrapperLookup lookup;
    final MultiNoiseBiomeSource biomes;
    final RegistryEntry<ChunkGeneratorSettings> settings;
    final NoiseConfig vanillaNoise;
    final NoiseChunkGenerator vanilla;
    final LogicalChunkGenerator logical;

    WorldgenSampling(long seed) {
        this(seed, registries());
    }

    WorldgenSampling(long seed, RegistryWrapper.WrapperLookup registries) {
        this.seed = seed;
        lookup = registries;
        settings = lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.OVERWORLD);
        biomes = MultiNoiseBiomeSource.create(lookup.getWrapperOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        vanillaNoise = NoiseConfig.create(settings.value(), lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), seed);
        vanilla = new NoiseChunkGenerator(biomes, settings);
        logical = newLogicalGenerator();
    }

    static synchronized RegistryWrapper.WrapperLookup registries() {
        if (registries == null) {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            registries = BuiltinRegistries.createWrapperLookup();
        }
        return registries;
    }

    LogicalChunkGenerator newLogicalGenerator() {
        var generator = new LogicalChunkGenerator(biomes, settings, new Identifier(SPACE.value()));
        generator.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), seed);
        return generator;
    }

    static FrameState tileFrame(BigInteger tileX, BigInteger tileZ) {
        BigInteger sectorsPerTile = BigInteger.valueOf(TILE / FrameConstants.SECTOR_BLOCKS);
        return new FrameState(new SimulationOrigin(SPACE, tileX.multiply(sectorsPerTile), tileZ.multiply(sectorsPerTile)), BigInteger.ZERO);
    }
}
