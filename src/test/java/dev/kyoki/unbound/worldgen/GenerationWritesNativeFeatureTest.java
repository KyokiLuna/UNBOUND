package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Optional;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.junit.jupiter.api.Test;

class GenerationWritesNativeFeatureTest {
    @Test void actualNativeOreSectionWritesAreAllRecordedWithoutRegionPlacement() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var blocks = new PalettedContainer<BlockState>(net.minecraft.block.Block.STATE_IDS, Blocks.STONE.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        var section = new ChunkSection(blocks, new ChunkSection(biomes).getBiomeContainer());
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(), new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getBottomY": return 0;
                case "getHeight": return 16;
                case "getTopY": if (args != null && args.length == 3) return 16; break;
                case "isValidForSetBlock": return !chunk.isOutOfHeightLimit((BlockPos)args[0]);
                case "getChunk":
                    assertEquals(0, args[0]); assertEquals(0, args[1]); return chunk;
                case "getBlockState": return chunk.getBlockState((BlockPos)args[0]);
                case "setBlockState": throw new AssertionError("native OreFeature must exercise its actual direct section path");
            }
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            throw new UnsupportedOperationException("Unexpected native ore dependency: " + method);
        });
        var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), 16);
        var feature = new OreFeature(OreFeatureConfig.CODEC);
        var writes = new GenerationWrites(); writes.register(chunk);
        assertTrue(writes.call(() -> feature.generate(new FeatureContext<>(Optional.empty(), world, null, Random.create(42), new BlockPos(8, 8, 8), config))));
        var recorded = writes.intents(chunk.getPos().toLong());
        assertFalse(recorded.isEmpty());
        int actual = 0;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var pos = new BlockPos(x, y, z);
            if (!chunk.getBlockState(pos).isOf(Blocks.IRON_ORE)) continue;
            actual++;
            assertEquals(Blocks.IRON_ORE.getDefaultState(), recorded.get(pos), "native OreFeature125 writes the hooked section method");
        }
        assertEquals(actual, recorded.size());
    }
}
