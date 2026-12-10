package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SkyIslands;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class VerticalTerrainGenerationTest {
    @Test void biomeOnlyGenerationMatchesCombinedTerrainPalettesAndRuntimeQueries() {
        record Window(String dimension, int bottom, int height) { }
        var registry = biomes();
        var pos = new ChunkPos(-1, 0);
        for (var window : java.util.List.of(new Window("overworld", -128, 128),
                new Window("amplified", -128, 544), new Window("amplified", 448, 64),
                new Window("nether", -96, 320))) {
            var generator = DimensionGenerationProfileTest.generator(window.dimension());
            var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
            var sampler = generator.noise(context).getMultiNoiseSampler();
            var height = HeightLimitView.create(window.bottom(), window.height());
            var biomeOnly = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, height, registry, null);
            var combined = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, height, registry, null);

            VerticalTerrainGeneration.populateBiomes(context, biomeOnly, registry, sampler);
            VerticalTerrainGeneration.apply(context, combined, registry, sampler);
            for (int index = 0; index < biomeOnly.getSectionArray().length; index++) {
                var actual = biomeOnly.getSection(index);
                var expected = combined.getSection(index);
                assertTrue(actual.isEmpty(), "BIOMES must leave the block palettes untouched");
                for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                    assertEquals(expected.getBiome(x, y, z), actual.getBiome(x, y, z), window.toString());

                int blockY = window.bottom() + index * 16 + 12;
                var runtime = VerticalTerrainGeneration.extensionBiome(context, pos.getStartX() + 4, blockY,
                        pos.getStartZ() + 8, registry);
                if (runtime != null) assertEquals(actual.getBiome(1, 3, 2), runtime, window.toString());
            }
            var band = dev.kyoki.unbound.spatial.VerticalTerrain.window(generator.verticalProfile(),
                    context.frame().verticalOrigin(), window.bottom(), height.getTopY());
            assertTrue(band.terrain(window.bottom()) || band.terrain(height.getTopY() - 1), window.toString());
        }
    }

    @Test void upperAmplifiedUsesVegetatedIslandsAndOverlappingChartsAgree() {
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var space = new SpaceId("unbound:overworld");
        var aFrame = new FrameState(SimulationOrigin.zero(space), BigInteger.ONE);
        var bFrame = new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), BigInteger.ONE, 1);
        var a = generator.context(aFrame);
        var b = generator.context(bFrame);
        var surface = surface(a, SkyIslands.Biome.FOREST);
        var column = new ChunkPos(surface);
        int startX = column.getStartX(), startZ = column.getStartZ();
        var left = chunk(column.x, column.z, -512, 1024);
        var right = chunk(column.x - 8192, column.z + 8192, -768, 1024);
        apply(a, left); apply(b, right);
        int grass = 0, wood = 0, air = 0;
        var at = new BlockPos.Mutable();
        for (int y = -512; y < 512; y++) for (int z = startZ; z < startZ + 16; z++) for (int x = startX; x < startX + 16; x++) {
            var state = left.getBlockState(at.set(x, y, z));
            assertEquals(state, right.getBlockState(at.set(x - 131072, y - 256, z + 131072)));
            if (state.isOf(Blocks.GRASS_BLOCK)) grass++;
            if (state.isOf(Blocks.OAK_LOG) || state.isOf(Blocks.BIRCH_LOG) || state.isOf(Blocks.SPRUCE_LOG)) wood++;
            if (state.isAir()) air++;
        }
        assertTrue(grass > 0 && wood > 0 && air > 0, "native palettes must have exposed soil, trees and open sky: " + grass + "/" + wood + "/" + air);
        var registry = biomes();
        for (int y = -512; y < 512; y += 4) {
            var biome = VerticalTerrainGeneration.extensionBiome(a, startX + 8, y, startZ + 8, registry).getKey().orElseThrow();
            assertFalse(biome.getValue().getPath().endsWith("_caves"));
            assertNotEquals(net.minecraft.world.biome.BiomeKeys.DEEP_DARK, biome);
        }
    }

    @Test void generatedSkyBiomesHaveTheirOwnSurfaceAndNativeBiomePalettes() {
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var space = new SpaceId(generator.logicalDimension().toString());
        var context = generator.context(new FrameState(SimulationOrigin.zero(space), BigInteger.ONE));
        for (var biome : java.util.List.of(SkyIslands.Biome.TAIGA, SkyIslands.Biome.MUSHROOM_FIELDS)) {
            var surface = surface(context, biome);
            var column = new ChunkPos(surface);
            int bottom = Math.floorDiv(surface.getY(), 16) * 16 - 32;
            var chunk = chunk(column.x, column.z, bottom, 80);
            apply(context, chunk);
            assertTrue(chunk.getBlockState(surface).isOf(biome == SkyIslands.Biome.TAIGA ? Blocks.PODZOL : Blocks.MYCELIUM));
            var decoration = biome == SkyIslands.Biome.TAIGA ? Blocks.SPRUCE_LOG : Blocks.MUSHROOM_STEM;
            assertTrue(java.util.Arrays.stream(chunk.getSectionArray()).anyMatch(section -> section.hasAny(state -> state.isOf(decoration))));
            chunk.setStatus(net.minecraft.world.chunk.ChunkStatus.BIOMES);
            int quartY = Math.floorDiv(surface.getY(), 4);
            var stored = chunk.getBiomeForNoiseGen(surface.getX() / 4, quartY, surface.getZ() / 4);
            assertEquals(biome == SkyIslands.Biome.TAIGA ? net.minecraft.world.biome.BiomeKeys.TAIGA
                    : net.minecraft.world.biome.BiomeKeys.MUSHROOM_FIELDS, stored.getKey().orElseThrow());
            assertEquals(stored.getKey(), VerticalTerrainGeneration.extensionBiome(context, surface.getX(), quartY * 4, surface.getZ(), biomes()).getKey());
        }
    }

    private static BlockPos surface(GenerationContext context, SkyIslands.Biome biome) {
        var islands = VerticalTerrainGeneration.skyIslands(context, 0, 0, 0);
        for (int y : new int[]{-320, -64, 192, 448}) {
            for (int z = 24; z < 8192; z += 64) for (int x = 24; x < 8192; x += 64) {
                var column = islands.column(x, y, z);
                if (column.biome() == biome && column.surface() - column.bottom() >= 20
                        && (biome != SkyIslands.Biome.TAIGA || column.podzol()))
                    return new BlockPos(x, column.surface(), z);
            }
        }
        throw new AssertionError("No substantial sky terrain for " + biome);
    }

    @Test void deepAndSkyOreRecipesComeFromNativeBiomeRegistrations() {
        var nether = DimensionGenerationProfileTest.generator("nether");
        var amplified = DimensionGenerationProfileTest.generator("amplified");
        var registry = biomes();
        var netherDefinitions = recipeIds(nether, registry);
        var skyDefinitions = recipeIds(amplified, registry);
        assertTrue(netherDefinitions.contains("ore_quartz_nether"));
        assertTrue(netherDefinitions.contains("ore_debris_small"));
        assertFalse(netherDefinitions.contains("ore_copper"));
        assertTrue(skyDefinitions.contains("ore_copper"));
        assertTrue(skyDefinitions.contains("ore_emerald"), "sky biomes include native mountain ore registrations");
        assertFalse(skyDefinitions.contains("ore_quartz_nether"));
        assertTrue(recipeIds(DimensionGenerationProfileTest.generator("end"), registry).isEmpty());
    }

    private static java.util.Set<String> recipeIds(LogicalChunkGenerator generator,
            net.minecraft.registry.Registry<net.minecraft.world.biome.Biome> registry) {
        var expected = new java.util.IdentityHashMap<net.minecraft.world.gen.feature.PlacedFeature, String>();
        for (var biome : VerticalTerrainGeneration.oreBiomes(generator.verticalProfile(), registry))
            for (var step : biome.value().getGenerationSettings().getFeatures()) for (var entry : step)
                entry.getKey().ifPresent(key -> expected.put(entry.value(), key.getValue().getPath()));
        return ExtensionOreGeneration.discover(generator, VerticalTerrainGeneration.oreBiomes(generator.verticalProfile(), registry))
                .stream().map(recipe -> expected.get(recipe.placed())).collect(java.util.stream.Collectors.toSet());
    }

    @Test void nativeHeightBandMappingWorksBeyondAnyPrimitiveAxis() {
        var huge = dev.kyoki.unbound.spatial.ExactInteger.pow2(dev.kyoki.unbound.spatial.ExactInteger.of(Integer.MAX_VALUE));
        // 2^(2^31-1) = 128 mod 384 (positive multiple of 128 and 2 mod 3).
        assertEquals(192, ExtensionOreGeneration.bandOffset(huge, -64, 384));
        assertEquals(320, ExtensionOreGeneration.bandOffset(huge.negate(), -64, 384));
        var exponent = dev.kyoki.unbound.spatial.ExactInteger.pow2(dev.kyoki.unbound.spatial.ExactInteger.of(4097));
        assertFalse(exponent.isDense());
        var nested = dev.kyoki.unbound.spatial.ExactInteger.pow2(exponent);
        assertEquals(320, ExtensionOreGeneration.bandOffset(nested, -64, 384));
        assertEquals(192, ExtensionOreGeneration.bandOffset(nested.negate(), -64, 384));
        assertEquals(0, ExtensionOreGeneration.bandOffset(nested, 0, 128));
        var random = new java.util.Random(1478);
        for (int width : new int[]{1, 16, 128, 272, 384, 512, 1536}) for (int i = 0; i < 48; i++) {
            var y = new BigInteger(280, random);
            if ((i & 1) != 0) y = y.negate();
            int expected = y.add(BigInteger.valueOf(64)).mod(BigInteger.valueOf(width)).intValueExact();
            assertEquals(expected, ExtensionOreGeneration.bandOffset(dev.kyoki.unbound.spatial.ExactInteger.of(y), -64, width));
        }
        var named = dev.kyoki.unbound.spatial.ExactInteger.parse("TREE(3)-65");
        assertEquals(383, ExtensionOreGeneration.bandOffset(named, -64, 384));
        assertEquals(0, ExtensionOreGeneration.bandOffset(named.add(dev.kyoki.unbound.spatial.ExactInteger.ONE), -64, 384));
    }

    @Test void coordinateDependentOreCountsSampleTheAtlasButKeepOriginalCandidates() {
        var random = net.minecraft.util.math.random.Random.create(31L);
        var origin = new BlockPos(5, 62, 9);
        for (var modifier : java.util.List.of(
                net.minecraft.world.gen.placementmodifier.NoiseBasedCountPlacementModifier.of(10, 63, 1),
                net.minecraft.world.gen.placementmodifier.NoiseThresholdCountPlacementModifier.of(0, 0, 3))) {
            long referenceAtOwnerZero = modifier.getPositions(null, random, origin).count();
            boolean varies = false;
            for (int i = 1; i <= 9; i++) {
                int x = i * 173, z = i * 197;
                long expected = modifier.getPositions(null, random, origin.add(x, 0, z)).count();
                var actual = ExtensionOreGeneration.positions(modifier, null, random, origin, x, z).toList();
                assertEquals(expected, actual.size());
                for (BlockPos placed : actual) assertSame(origin, placed);
                varies |= expected != referenceAtOwnerZero;
            }
            assertTrue(varies, "the production count is not frozen at owner-local zero");
        }
    }

    @Test void realProtoChunksContainDeepHostRockAndCavesAtHugeYAndAgreeAcrossCharts() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var space = new SpaceId("unbound:overworld");
        BigInteger far = BigInteger.TEN.pow(100).negate();
        var a = generator.context(new FrameState(SimulationOrigin.zero(space), far));
        var b = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), far));
        var left = chunk(0, 0, -128, 256);
        var right = chunk(-8192, 8192, -128, 256);
        apply(a, left); apply(b, right);
        int rock = 0, cave = 0;
        var pos = new BlockPos.Mutable();
        for (int y = -128; y < 128; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var state = left.getBlockState(pos.set(x, y, z));
            assertEquals(state, right.getBlockState(pos.set(x - 131072, y, z + 131072)));
            assertFalse(state.isOf(Blocks.BEDROCK));
            if (state.isAir()) cave++; else rock++;
        }
        assertTrue(rock > 0 && cave > 0, "native palettes contain actual rock and open caves");
    }

    @Test void netherExtendsInBothDirectionsWhileAnArbitraryUpperColumnCanRemainOpenSky() {
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            for (int sign : new int[]{-1, 1}) {
                var context = generator.context(new FrameState(SimulationOrigin.zero(new SpaceId(generator.logicalDimension().toString())), BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(sign))));
                var chunk = chunk(0, 0, -128, 256); apply(context, chunk);
                int blocks = 0;
                for (var section : chunk.getSectionArray()) if (!section.isEmpty()) blocks++;
                assertEquals(dimension.equals("nether") || dimension.equals("overworld") && sign < 0, blocks > 0, dimension + " direction " + sign);
            }
        }
    }

    @Test void nativeBedrockFacesAreReplacedAndNativeFeatureBlocksRemain() {
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
            var chunk = chunk(0, 0, -64, 384);
            var p = new BlockPos(1, dimension.equals("overworld") ? -64 : 0, 1);
            chunk.setBlockState(p, Blocks.BEDROCK.getDefaultState(), false);
            var feature = new BlockPos(2, 140, 2);
            chunk.setBlockState(feature, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            apply(context, chunk);
            assertFalse(chunk.getBlockState(p).isOf(Blocks.BEDROCK));
            assertFalse(chunk.getBlockState(p).isAir());
            assertTrue(chunk.getBlockState(feature).isOf(Blocks.DIAMOND_BLOCK));
        }
    }

    private static net.minecraft.registry.Registry<net.minecraft.world.biome.Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new net.minecraft.registry.SimpleRegistry<net.minecraft.world.biome.Biome>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> net.minecraft.registry.Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }

    private static ProtoChunk chunk(int x, int z, int bottom, int height) {
        return new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(bottom, height),
                biomes(), null);
    }
    private static void apply(GenerationContext context, ProtoChunk chunk) {
        VerticalTerrainGeneration.apply(context, chunk, biomes(),
                context.generator().noise(context.generator().context(FrameState.zero(context.frame().space()))).getMultiNoiseSampler());
    }
}
