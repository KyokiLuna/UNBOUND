package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import org.junit.jupiter.api.Test;

class DimensionGenerationProfileTest {
    @Test void contentBandRetainsTheNativeDimensionBuildHeightAboveItsNoiseShape() {
        var view = HeightLimitView.create(-2032, 4064);
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = generator(dimension);
            assertEquals(dimension.equals("overworld"), generator.hasSkyLight(), "native Nether and End profiles never acquire skylight");
            var band = generator.nativeStratum().physicalBand(BigInteger.ZERO, view.getBottomY(), view.getTopY()).orElseThrow();
            var shape = generator.settings().value().generationShapeConfig();
            assertEquals(shape.minimumY(), band.minY());
            assertEquals(dimension.equals("overworld") ? shape.minimumY() + shape.height() : 256, band.maxYExclusive(),
                    "vanilla Nether/End dimension height is 256 even though noise shape stops at 128; End-city tops need the complete feature window");
            assertTrue(generator.nativeStratum().physicalBand(BigInteger.TEN.pow(100), -2032, 2032).isEmpty());
            assertTrue(generator.nativeStratum().physicalBand(BigInteger.TEN.pow(100).negate(), -2032, 2032).isEmpty());
        }
    }

    @Test void nativeCanonicalLightSolveRespectsDimensionsWithoutSky() {
        var generator = generator("end");
        var biomes = new net.minecraft.registry.SimpleRegistry<net.minecraft.world.biome.Biome>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        net.minecraft.registry.Registry.register(biomes, BiomeKeys.THE_END,
                WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.THE_END).value());
        // ChunkSection.java:40 always constructs its initial palette with the native PLAINS entry.
        net.minecraft.registry.Registry.register(biomes, BiomeKeys.PLAINS,
                WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var chunks = new java.util.HashMap<Long, net.minecraft.world.chunk.ProtoChunk>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var chunk = new net.minecraft.world.chunk.ProtoChunk(new net.minecraft.util.math.ChunkPos(x, z), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                    HeightLimitView.create(0, 128), biomes, null);
            chunks.put(chunk.getPos().toLong(), chunk);
        }
        chunks.get(0L).setBlockState(new net.minecraft.util.math.BlockPos(8, 64, 8), net.minecraft.block.Blocks.GLOWSTONE.getDefaultState(), false);
        var light = CanonicalLighting.solve(new net.minecraft.util.math.ChunkPos(0, 0), chunks, generator.hasSkyLight());
        assertEquals(15, light.light(net.minecraft.world.LightType.BLOCK, 8, 64, 8));
        assertEquals(14, light.light(net.minecraft.world.LightType.BLOCK, 9, 64, 8));
        assertEquals(0, light.light(net.minecraft.world.LightType.SKY, 8, 64, 8));
        assertEquals(0, light.light(net.minecraft.world.LightType.SKY, 0, 127, 0));
    }

    @Test void endCentralBiomeBelongsToTheLogicalOriginInEveryFrame() {
        var generator = generator("end");
        SpaceId space = new SpaceId("unbound:the_end");
        var zero = generator.context(FrameState.zero(space));
        var moved = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), BigInteger.ZERO));
        var far = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate()), BigInteger.ZERO));
        assertTrue(zero.call(() -> generator.getBiomeSource().getBiome(0, 16, 0, generator.noise(zero).getMultiNoiseSampler())).matchesKey(BiomeKeys.THE_END));
        assertTrue(moved.call(() -> generator.getBiomeSource().getBiome(-32768, 16, 32768, generator.noise(moved).getMultiNoiseSampler())).matchesKey(BiomeKeys.THE_END));
        assertFalse(far.call(() -> generator.getBiomeSource().getBiome(0, 16, 0, generator.noise(far).getMultiNoiseSampler())).matchesKey(BiomeKeys.THE_END));
        for (int x : new int[]{-300, -256, 0, 256, 300}) for (int z : new int[]{-300, 0, 300}) {
            var expected = zero.call(() -> generator.getBiomeSource().getBiome(x, 16, z, generator.noise(zero).getMultiNoiseSampler()));
            var actual = moved.call(() -> generator.getBiomeSource().getBiome(x - 32768, 16, z + 32768, generator.noise(moved).getMultiNoiseSampler()));
            assertEquals(expected, actual, "actual End biomes must follow logical terrain across the physical origin");
        }
    }

    @Test void endIslandFieldIsBoundedAndFrameIndependentAtHugeCoordinates() {
        var generator = generator("end");
        SpaceId space = new SpaceId("unbound:the_end");
        var origin = new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var a = generator.context(new FrameState(origin, BigInteger.ZERO));
        var b = generator.context(new FrameState(new SimulationOrigin(space, origin.sectorX().add(BigInteger.ONE), origin.sectorZ().subtract(BigInteger.ONE)), BigInteger.ZERO));
        var kernel = new EndIslandNoise(generator.worldSeed());
        for (int x : new int[]{-4096, 0, 129, 16000}) for (int z : new int[]{-71, 0, 20000}) {
            double left = kernel.sample(a, x, z), right = kernel.sample(b, x - 131072, z + 131072);
            assertEquals(left, right, 1e-12);
            assertTrue(Double.isFinite(left));
            assertTrue(left >= -0.84375 && left <= 0.5625);
        }
        var zero = generator.context(FrameState.zero(space));
        var nativeField = generator.tile(generator.worldSeed()).nodes().stream()
                .filter(n -> n.getClass() == net.minecraft.world.gen.densityfunction.DensityFunctionTypes.EndIslands.class).findFirst().orElseThrow();
        for (int x : new int[]{-128, -32, 0, 64, 128}) for (int z : new int[]{-96, 0, 96})
            assertEquals(nativeField.sample(new net.minecraft.world.gen.densityfunction.DensityFunction.UnblendedNoisePos(x, 64, z)), kernel.sample(zero, x, z),
                    "the original finite central island remains at its logical address");
    }

    @Test void endCenterAddressNeverNarrowsADistantLogicalAxis() {
        SpaceId space = new SpaceId("unbound:the_end");
        var huge = new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        assertTrue(EndGenerationAddress.nearOrigin(huge, 0, 0, 2048).isEmpty());
        assertFalse(EndGenerationAddress.centralBiome(huge, 0, 0));
        var shifted = new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate());
        assertTrue(EndGenerationAddress.centralBiome(shifted, -32768, 32768));
        assertEquals(new EndGenerationAddress.Column(31, -21), EndGenerationAddress.nearOrigin(shifted, 31 - 131072, -21 + 131072, 2048).orElseThrow());
    }

    @Test void customNoiseSettingsKeepTheirAuthoredNativeBandAndBiomeSource() {
        var vanilla = generator("overworld");
        var custom = new LogicalChunkGenerator(vanilla.getBiomeSource(), net.minecraft.registry.entry.RegistryEntry.of(vanilla.settings().value()),
                new Identifier("fixture", "custom_dimension"));
        assertEquals(dev.kyoki.unbound.spatial.VerticalTerrain.Profile.NATIVE, custom.verticalProfile());
        assertSame(custom.nativeStratum(), custom.stratum());
        assertSame(vanilla.getBiomeSource(), custom.getBiomeSource());
        assertFalse(custom.verticalProfile().extendsAt(BigInteger.TEN.pow(30).negate()));
        assertFalse(custom.verticalProfile().extendsAt(BigInteger.TEN.pow(30)));
    }

    static LogicalChunkGenerator generator(String dimension) {
        var lookup = WorldgenSampling.registries();
        var key = switch (dimension) {
            case "nether" -> ChunkGeneratorSettings.NETHER;
            case "amplified" -> ChunkGeneratorSettings.AMPLIFIED;
            case "end" -> ChunkGeneratorSettings.END;
            default -> ChunkGeneratorSettings.OVERWORLD;
        };
        BiomeSource biomes = dimension.equals("end") ? TheEndBiomeSource.createVanilla(lookup.getWrapperOrThrow(RegistryKeys.BIOME))
                : MultiNoiseBiomeSource.create(lookup.getWrapperOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                        .getOrThrow(dimension.equals("nether") ? MultiNoiseBiomeSourceParameterLists.NETHER : MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        var generator = new LogicalChunkGenerator(biomes, lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(key),
                new Identifier("unbound", dimension.equals("overworld") || dimension.equals("amplified") ? "overworld" : "the_" + dimension));
        generator.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        return generator;
    }
}
