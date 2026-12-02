package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SimulationOrigin;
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
        var left = chunk(8, 8, -512, 1024);
        var right = chunk(8 - 8192, 8 + 8192, -768, 1024);
        var a = generator.context(aFrame);
        var b = generator.context(bFrame);
        apply(a, left); apply(b, right);
        int grass = 0, wood = 0, air = 0;
        var at = new BlockPos.Mutable();
        for (int y = -512; y < 512; y++) for (int z = 128; z < 144; z++) for (int x = 128; x < 144; x++) {
            var state = left.getBlockState(at.set(x, y, z));
            assertEquals(state, right.getBlockState(at.set(x - 131072, y - 256, z + 131072)));
            if (state.isOf(Blocks.GRASS_BLOCK)) grass++;
            if (state.isOf(Blocks.OAK_LOG) || state.isOf(Blocks.BIRCH_LOG) || state.isOf(Blocks.SPRUCE_LOG)) wood++;
            if (state.isAir()) air++;
        }
        assertTrue(grass > 0 && wood > 0 && air > 0, "native palettes must have exposed soil, trees and open sky: " + grass + "/" + wood + "/" + air);
        var registry = biomes();
        for (int y = -512; y < 512; y += 4) {
            var biome = VerticalTerrainGeneration.extensionBiome(a, 136, y, 136, registry).getKey().orElseThrow();
            assertFalse(biome.getValue().getPath().endsWith("_caves"));
            assertNotEquals(net.minecraft.world.biome.BiomeKeys.DEEP_DARK, biome);
        }
    }

    @Test void generatedSandyShoreDescendsIntoAirAndItsBiomeMatchesTheRuntimeQuery() {
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var space = new SpaceId(generator.logicalDimension().toString());
        var context = generator.context(new FrameState(SimulationOrigin.zero(space), BigInteger.ONE));
        var islands = VerticalTerrainGeneration.skyIslands(context, 0, 0, 0);
        BlockPos beach = null;
        var centerY = 120;
        for (int z = 4; z < 252 && beach == null; z += 4) for (int x = 4; x < 252; x += 4) {
            var shape = islands.column(x, centerY, z);
            if (shape.shore() && shape.climate() >= -0.39
                    && (!islands.column(x + 4, centerY, z).contains(shape.surface())
                        || !islands.column(x - 4, centerY, z).contains(shape.surface()))) {
                beach = new BlockPos(x, shape.surface(), z);
                break;
            }
        }
        assertNotNull(beach, "a real island exposes a sand shelf beside open air");
        var column = new ChunkPos(beach);
        var chunk = chunk(column.x, column.z, 64, 256);
        apply(context, chunk);
        assertTrue(chunk.getBlockState(beach).isOf(Blocks.SAND));
        assertTrue(chunk.getBlockState(beach.down()).isOf(Blocks.SANDSTONE));
        assertTrue(chunk.getBlockState(beach.up()).isAir());
        chunk.setStatus(net.minecraft.world.chunk.ChunkStatus.BIOMES);
        int quartY = Math.floorDiv(beach.getY(), 4);
        var stored = chunk.getBiomeForNoiseGen(beach.getX() / 4, quartY, beach.getZ() / 4);
        assertTrue(stored.matchesKey(net.minecraft.world.biome.BiomeKeys.BEACH), "native biome palette uses the actual shore");
        assertEquals(stored.getKey(), VerticalTerrainGeneration.extensionBiome(context, beach.getX(), quartY * 4, beach.getZ(), biomes()).getKey());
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
