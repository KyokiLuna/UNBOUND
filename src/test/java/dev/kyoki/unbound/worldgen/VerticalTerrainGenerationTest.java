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
