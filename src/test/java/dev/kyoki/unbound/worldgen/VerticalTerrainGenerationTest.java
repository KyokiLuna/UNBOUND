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

    @Test void extensionMineralBandsCoverEveryVanillaOreFamily() {
        for (boolean deep : new boolean[]{false, true}) {
            var blocks = new java.util.HashSet<net.minecraft.block.Block>();
            for (int i = -100; i <= 100; i++) blocks.add(VerticalTerrainGeneration.solidBlock(
                    dev.kyoki.unbound.spatial.VerticalTerrain.Profile.AMPLIFIED, deep, 0, i / 100.0).getBlock());
            assertEquals(8, blocks.stream().filter(block -> net.minecraft.registry.Registries.BLOCK.getId(block).getPath().endsWith("_ore")).count());
        }
        assertTrue(VerticalTerrainGeneration.solidBlock(dev.kyoki.unbound.spatial.VerticalTerrain.Profile.NETHER, false, 0, .95)
                .isOf(Blocks.ANCIENT_DEBRIS));
    }

    @Test void freshExtensionPalettesActuallyContainAllOreFamilies() {
        var upper = ores("amplified", 1);
        var lower = ores("overworld", -1);
        var netherAbove = ores("nether", 1);
        var netherBelow = ores("nether", -1);
        var overworld = java.util.Set.of(Blocks.COAL_ORE, Blocks.COPPER_ORE, Blocks.IRON_ORE, Blocks.GOLD_ORE,
                Blocks.REDSTONE_ORE, Blocks.LAPIS_ORE, Blocks.DIAMOND_ORE, Blocks.EMERALD_ORE);
        var deepslate = java.util.Set.of(Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_COPPER_ORE, Blocks.DEEPSLATE_IRON_ORE,
                Blocks.DEEPSLATE_GOLD_ORE, Blocks.DEEPSLATE_REDSTONE_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
                Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
        var nether = java.util.Set.of(Blocks.NETHER_GOLD_ORE, Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS);
        assertEquals(overworld, upper.keySet(), "upper Amplified deposits");
        assertEquals(deepslate, lower.keySet(), "deep Overworld deposits");
        for (var counts : java.util.List.of(netherAbove, netherBelow)) {
            assertEquals(nether, counts.keySet(), "Nether deposits extend in both directions");
            assertTrue(counts.get(Blocks.ANCIENT_DEBRIS) < Math.min(counts.get(Blocks.NETHER_GOLD_ORE), counts.get(Blocks.NETHER_QUARTZ_ORE)) / 32,
                    "ancient debris must remain markedly rarer than Nether gold: " + counts);
        }
    }

    private static java.util.Map<net.minecraft.block.Block, Integer> ores(String profile, int direction) {
        var generator = DimensionGenerationProfileTest.generator(profile);
        var space = new SpaceId(generator.logicalDimension().toString());
        var frame = new FrameState(SimulationOrigin.zero(space), BigInteger.TEN.pow(30).multiply(BigInteger.valueOf(direction)));
        var context = generator.context(frame);
        var registry = biomes();
        var sampler = generator.noise(generator.context(FrameState.zero(space))).getMultiNoiseSampler();
        var counts = new java.util.HashMap<net.minecraft.block.Block, Integer>();
        for (int i = 0; i < 12; i++) {
            var pos = new ChunkPos(8 + i * 16, 8 + (i * 23 & 3) * 16);
            var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-256, 512), registry, null);
            VerticalTerrainGeneration.apply(context, chunk, registry, sampler);
            for (var section : chunk.getSectionArray()) section.getBlockStateContainer().count((state, count) -> {
                var block = state.getBlock();
                if (net.minecraft.registry.Registries.BLOCK.getId(block).getPath().endsWith("_ore") || block == Blocks.ANCIENT_DEBRIS)
                    counts.merge(block, count, Integer::sum);
            });
        }
        System.out.println("UNBOUND_ORE_SAMPLE " + profile + "/" + direction + " " + counts);
        return counts;
    }

    @Test void realProtoChunksContainDeepRockCavesAndOresAtHugeYAndAgreeAcrossCharts() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var space = new SpaceId("unbound:overworld");
        BigInteger far = BigInteger.TEN.pow(100).negate();
        var a = generator.context(new FrameState(SimulationOrigin.zero(space), far));
        var b = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), far));
        var left = chunk(0, 0, -128, 256);
        var right = chunk(-8192, 8192, -128, 256);
        apply(a, left); apply(b, right);
        int rock = 0, cave = 0, ores = 0;
        var pos = new BlockPos.Mutable();
        for (int y = -128; y < 128; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var state = left.getBlockState(pos.set(x, y, z));
            assertEquals(state, right.getBlockState(pos.set(x - 131072, y, z + 131072)));
            assertFalse(state.isOf(Blocks.BEDROCK));
            if (state.isAir()) cave++; else rock++;
            if (state.isOf(Blocks.DEEPSLATE_DIAMOND_ORE) || state.isOf(Blocks.DEEPSLATE_IRON_ORE) || state.isOf(Blocks.DEEPSLATE_GOLD_ORE)) ores++;
        }
        assertTrue(rock > 0 && cave > 0, "native palettes contain actual rock and open caves");
        assertTrue(ores > 0, "native palettes contain usable ores");
    }

    @Test void netherExtendsInBothDirectionsWhileDefaultUpperOverworldAndOuterEndStayVoid() {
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
