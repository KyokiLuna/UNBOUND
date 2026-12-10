package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.DungeonFeature;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.junit.jupiter.api.Test;

class GenerationWritesNativeFeatureTest {
    @Test void aCachedNonsolidDungeonFloorProvesStockRejectionWithoutOpeningANeighbor() {
        var origin = new BlockPos(2, 8, 2);
        var expectedRandom = Random.create(42);
        int radiusX = expectedRandom.nextInt(2) + 3, radiusZ = expectedRandom.nextInt(2) + 3;
        var biomes = biomes();
        var ready = stoneChunk(biomes, -1, 0);
        var cached = Map.of(ready.getPos().toLong(), ready);
        var hole = new BlockPos(origin.getX() - radiusX, origin.getY() - 1, 0);
        assertFalse(FeatureIsolation.cachedDungeonBoundaryRejection(cached, origin, radiusX, radiusZ));
        ready.setBlockState(hole, Blocks.TORCH.getDefaultState(), false);
        assertFalse(ready.getBlockState(hole).isAir());
        assertTrue(FeatureIsolation.cachedDungeonBoundaryRejection(cached, origin, radiusX, radiusZ));
        assertEquals(1, cached.size());

        var opened = new HashMap<>(cached);
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getBlockState")) {
                        var pos = (BlockPos)args[0];
                        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
                        return opened.computeIfAbsent(ChunkPos.toLong(x, z), ignored -> stoneChunk(biomes, x, z)).getBlockState(pos);
                    }
                    throw new AssertionError("Unexpected native dungeon dependency: " + method);
                });
        var random = Random.create(42);
        var nativePlacement = new FeatureContext<>(Optional.empty(), world, null, random, origin, DefaultFeatureConfig.INSTANCE);
        assertFalse(new DungeonFeature(DefaultFeatureConfig.CODEC).generate(nativePlacement));
        assertEquals(expectedRandom.nextLong(), random.nextLong());
        assertTrue(opened.containsKey(ChunkPos.toLong(-1, -1)));
    }

    @Test void aCachedFloorWitnessAvoidsAHeightOnlyNeighborWithoutChangingNativeOre() {
        var ordinary = stockOreAtChunkEdge(false);
        var accelerated = stockOreAtChunkEdge(true);
        assertTrue(ordinary.placed());
        assertFalse(ordinary.writes().isEmpty());
        assertEquals(ordinary.placed(), accelerated.placed());
        assertEquals(ordinary.writes(), accelerated.writes());
        assertEquals(ordinary.nextRandom(), accelerated.nextRandom());
        long diagonal = ChunkPos.toLong(-1, -1);
        assertTrue(ordinary.opened().contains(diagonal));
        assertFalse(accelerated.opened().contains(diagonal));
    }

    @Test void onlyPrimedFloorsInsideTheNativeSearchCanSupplyAWitness() {
        var origin = new BlockPos(3, 8, 3);
        var center = stoneChunk(biomes(), 0, 0);
        var chunks = Map.of(center.getPos().toLong(), center);
        var type = Heightmap.Type.OCEAN_FLOOR_WG;
        assertFalse(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -1, 4, -1, 7, 7));
        assertFalse(center.hasHeightmap(type));
        Heightmap.populateHeightmaps(center, java.util.Set.of(type));
        assertTrue(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -1, 16, -1, 7, 7));
        assertFalse(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -1, 17, -1, 7, 7));
        assertFalse(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -7, 4, -7, -1, -1));
    }

    private record EdgeOre(boolean placed, long nextRandom, java.util.Set<Long> opened,
                           Map<Long, List<Map.Entry<BlockPos, BlockState>>> writes) { }

    private static EdgeOre stockOreAtChunkEdge(boolean witness) {
        var biomes = biomes();
        var origin = new BlockPos(3, 8, 3);
        var loaded = new HashMap<Long, ProtoChunk>();
        var writes = new GenerationWrites();
        java.util.function.BiFunction<Integer, Integer, ProtoChunk> open = (x, z) -> loaded.computeIfAbsent(ChunkPos.toLong(x, z), key -> {
            var chunk = stoneChunk(biomes, x, z);
            Heightmap.populateHeightmaps(chunk, java.util.Set.of(Heightmap.Type.OCEAN_FLOOR_WG));
            writes.register(chunk);
            return chunk;
        });
        open.apply(0, 0);
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getBottomY": return 0;
                        case "getHeight": return 16;
                        case "isValidForSetBlock": return true;
                        case "getChunk": return open.apply((int)args[0], (int)args[1]);
                        case "getTopY":
                            if (method.getParameterCount() == 0) return InvocationHandler.invokeDefault(proxy, method, args);
                            // Pinned stock bounds for a size-16 ore at (3,8,3).
                            assertEquals(Heightmap.Type.OCEAN_FLOOR_WG, args[0]);
                            assertEquals(-1, args[1]);
                            assertEquals(-1, args[2]);
                            if (witness && FeatureIsolation.cachedOreFloorWitness(loaded, 0, 0, origin, -1, 4, -1, 7, 7)) return 4;
                            return open.apply(-1, -1).sampleHeightmap(Heightmap.Type.OCEAN_FLOOR_WG, 15, 15) + 1;
                    }
                    if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                    throw new AssertionError("Unexpected ore dependency: " + method);
                });
        var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), 16);
        var random = Random.create(42);
        var placement = new FeatureContext<>(Optional.empty(), world, null, random, origin, config);
        boolean placed = writes.call(() -> new OreFeature(OreFeatureConfig.CODEC).generate(placement));
        var ordered = new HashMap<Long, List<Map.Entry<BlockPos, BlockState>>>();
        for (long key : loaded.keySet()) {
            var changes = writes.intents(key);
            if (!changes.isEmpty()) ordered.put(key, List.copyOf(changes.entrySet()));
        }
        return new EdgeOre(placed, random.nextLong(), java.util.Set.copyOf(loaded.keySet()), ordered);
    }

    @Test void actualNativeOreSectionWritesAreAllRecordedWithoutRegionPlacement() {
        var chunk = stoneChunk(biomes(), 0, 0);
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

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return biomes;
    }

    private static ProtoChunk stoneChunk(Registry<Biome> biomes, int x, int z) {
        var blocks = new PalettedContainer<BlockState>(net.minecraft.block.Block.STATE_IDS, Blocks.STONE.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        var section = new ChunkSection(blocks, new ChunkSection(biomes).getBiomeContainer());
        return new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
    }
}
