package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import net.minecraft.world.gen.structure.StructureKeys;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.SimpleTickScheduler;
import org.junit.jupiter.api.Test;

class GenerationFeatureViewTest {
    @Test void nativeBiomeIndexingAndReadOnlyOreSectionLocksCopyNoPackedTerrainUntilTheFirstWrite() {
        var biomes = biomes(); var source = new CountingSection(biomes);
        var first = new GenerationFeatureSection(source, biomes); var second = new GenerationFeatureSection(source, biomes);
        var seen = new HashSet<RegistryEntry<Biome>>();
        for (var section : List.of(first, second)) {
            section.getBiomeContainer().forEachValue(seen::add); // ChunkGenerator.generateFeatures:274.
            section.lock();
            try { assertTrue(section.getBlockState(2, 4, 3).isOf(Blocks.STONE)); }
            finally { section.unlock(); } // ChunkSectionCache locks even entirely read-only neighbors.
            assertFalse(section.isEmpty()); assertFalse(section.hasRandomTicks());
        }
        assertEquals(1, seen.size()); assertEquals(0, source.paletteReads, "read-only native feature neighbors copy no block palette");
        first.setBlockState(2, 4, 3, Blocks.GOLD_BLOCK.getDefaultState(), false);
        first.setBlockState(4, 4, 3, Blocks.DIAMOND_BLOCK.getDefaultState());
        assertEquals(1, source.paletteReads, "one first native write copies one section, subsequent writes reuse it");
        assertTrue(source.getBlockState(2, 4, 3).isOf(Blocks.STONE));
        assertTrue(second.getBlockState(2, 4, 3).isOf(Blocks.STONE));
        // Requests for a genuinely mutable container are a conservative private escape.
        second.getBlockStateContainer().swapUnsafe(2, 4, 3, Blocks.IRON_ORE.getDefaultState());
        assertEquals(2, source.paletteReads); assertTrue(source.getBlockState(2, 4, 3).isOf(Blocks.STONE));
        var sliced = second.getBiomeContainer().slice(); sliced.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.DESERT));
        assertEquals(biomes.entryOf(BiomeKeys.PLAINS), second.getBiome(1, 1, 1));
    }

    @Test void mergedSnapshotsReuseOnlyUntouchedImmutableSections() {
        var biomes = biomes();
        var source = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA,
                HeightLimitView.create(0, 32), biomes, null);
        var lower = new BlockPos(3, 4, 5);
        var upper = lower.up(16);
        source.setBlockState(lower, Blocks.STONE.getDefaultState(), false);
        source.setBlockState(upper, Blocks.DIRT.getDefaultState(), false);
        source.setStatus(ChunkStatus.CARVERS);
        var raw = snapshot(source, biomes);
        var merge = raw.featureView();
        merge.setBlockState(lower, Blocks.GOLD_BLOCK.getDefaultState(), false);
        var escapedPalette = merge.getSection(0).getBlockStateContainer();
        merge.setStatus(ChunkStatus.FEATURES);
        var merged = snapshot(merge, biomes);

        var rawSections = raw.lightingView().getSectionArray();
        var mergedSections = merged.lightingView().getSectionArray();
        assertNotSame(rawSections[0], mergedSections[0], "a changed section cannot borrow from CARVERS");
        assertSame(rawSections[1], mergedSections[1], "an untouched section should retain its immutable backing");
        escapedPalette.swapUnsafe(3, 4, 5, Blocks.DIAMOND_BLOCK.getDefaultState());
        merge.setBlockState(upper, Blocks.IRON_BLOCK.getDefaultState(), false);
        var later = merged.instantiate();
        assertTrue(later.getBlockState(lower).isOf(Blocks.GOLD_BLOCK));
        assertTrue(later.getBlockState(upper).isOf(Blocks.DIRT));
        later.setBlockState(upper, Blocks.AIR.getDefaultState(), false);
        assertTrue(raw.instantiate().getBlockState(lower).isOf(Blocks.STONE));
        assertTrue(raw.instantiate().getBlockState(upper).isOf(Blocks.DIRT));
        assertTrue(merged.instantiate().getBlockState(upper).isOf(Blocks.DIRT));
    }

    @Test void actualNativeOreAndItsRecordedContributionMatchAnEagerOwnerExactly() {
        var biomes = biomes(); var source = chunk(biomes, new CountingSection(biomes));
        var snapshot = snapshot(source, biomes);
        var eager = snapshot.instantiate(); var lazy = snapshot.featureView(); var untouched = snapshot.featureView();
        var expected = ore(eager); var actual = ore(lazy);
        assertEquals(expected, actual, "direct native OreFeature writes and complete metadata contribution preserve identity/order");
        assertFalse(actual.blocks().isEmpty());
        int ores = 0;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var pos = new BlockPos(x, y, z);
            assertEquals(eager.getBlockState(pos), lazy.getBlockState(pos));
            assertTrue(source.getBlockState(pos).isOf(Blocks.STONE));
            assertTrue(untouched.getBlockState(pos).isOf(Blocks.STONE));
            if (lazy.getBlockState(pos).isOf(Blocks.IRON_ORE)) ores++;
        }
        assertEquals(ores, actual.blocks().size(), "every actual direct ore placement appears once in the final intent");
    }

    @Test void parallelOwnersGrowIndependentPalettesAndKeepSeparateNativeWriteScopes() throws Exception {
        var biomes = biomes(); var source = chunk(biomes, new ChunkSection(biomes)); var snapshot = snapshot(source, biomes);
        var states = Registries.BLOCK.stream().map(Block::getDefaultState).filter(state -> !state.isAir()).distinct().limit(40).toList();
        var workers = Executors.newFixedThreadPool(2);
        try {
            var tasks = new ArrayList<java.util.concurrent.Future<ProtoChunk>>();
            for (int owner = 0; owner < 2; owner++) {
                final int variant = owner;
                tasks.add(workers.submit(() -> {
                    var chunk = snapshot.featureView(); var writes = new GenerationWrites(); writes.register(chunk);
                    writes.call(() -> {
                        for (int i = 0; i < states.size(); i++)
                            chunk.setBlockState(new BlockPos(i % 16, 4 + i / 16, 3), states.get((i + variant) % states.size()), false);
                        return null;
                    });
                    assertEquals(states.size(), writes.intents(chunk.getPos().toLong()).size()); return chunk;
                }));
            }
            var first = tasks.get(0).get(20, TimeUnit.SECONDS); var second = tasks.get(1).get(20, TimeUnit.SECONDS);
            for (int i = 0; i < states.size(); i++) {
                var pos = new BlockPos(i % 16, 4 + i / 16, 3);
                assertEquals(states.get(i), first.getBlockState(pos));
                assertEquals(states.get((i + 1) % states.size()), second.getBlockState(pos));
                assertTrue(source.getBlockState(pos).isAir());
            }
            assertTrue(snapshot.featureView().getBlockState(new BlockPos(2, 4, 3)).isAir());
        } finally { workers.shutdownNow(); }
    }

    @Test void lazyTerrainStillHasPrivateLivePendingAndStructureMetadataQueuesAndEntities() {
        var biomes = biomes(); var source = chunk(biomes, new ChunkSection(biomes)); var pos = new BlockPos(3, 4, 5);
        source.setBlockState(pos, Blocks.CHEST.getDefaultState(), false);
        var chest = new ChestBlockEntity(pos, Blocks.CHEST.getDefaultState()); chest.setStack(0, new ItemStack(Items.DIAMOND, 7));
        source.setBlockEntity(chest);
        var pending = new NbtCompound(); pending.putString("id", "DUMMY"); pending.putInt("x", 4); pending.putInt("y", 4); pending.putInt("z", 5);
        source.addPendingBlockEntityNbt(pending); source.markBlockForPostProcessing(pos);
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.CHEST, pos, 10, 3));
        source.getOrCreateCarvingMask(GenerationStep.Carver.AIR).set(2, 4, 3);
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); source.addEntity(entity);
        var structure = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var piece = new DesertTempleGenerator(Random.create(1), 0, 0);
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
        source.addStructureReference(structure, new ChunkPos(2, 3).toLong());
        var snapshot = snapshot(source, biomes); var first = snapshot.featureView(); var second = snapshot.featureView();
        ((ChestBlockEntity)first.getBlockEntity(pos)).setStack(0, ItemStack.EMPTY);
        first.getBlockEntityNbts().get(new BlockPos(4, 4, 5)).putString("changed", "first");
        first.getStructureStart(structure).getChildren().get(0).translate(100, 0, 0); first.getStructureReferences(structure).clear();
        first.getEntities().get(0).putString("changed", "first"); first.getPostProcessingLists()[0].clear();
        first.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, pos.up(), 20, 4));
        first.getOrCreateCarvingMask(GenerationStep.Carver.AIR).set(4, 4, 4);
        assertEquals(7, ((ChestBlockEntity)second.getBlockEntity(pos)).getStack(0).getCount());
        assertFalse(second.getBlockEntityNbts().get(new BlockPos(4, 4, 5)).contains("changed"));
        assertEquals(piece.getBoundingBox().getMinX(), second.getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinX());
        assertEquals(1, second.getStructureReferences(structure).size()); assertFalse(second.getEntities().get(0).contains("changed"));
        assertEquals(1, second.getPostProcessingLists()[0].size()); assertEquals(1, second.getBlockTickScheduler().getTickCount());
        assertFalse(second.getCarvingMask(GenerationStep.Carver.AIR).get(4, 4, 4));
        assertEquals(7, chest.getStack(0).getCount());
    }

    private static FeatureIsolation.Contribution ore(ProtoChunk chunk) {
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(), new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getBottomY": return 0;
                case "getHeight": return 16;
                case "getTopY": if (args != null && args.length == 3) return 16; break;
                case "isValidForSetBlock": return !chunk.isOutOfHeightLimit((BlockPos)args[0]);
                case "getChunk": assertEquals(0, args[0]); assertEquals(0, args[1]); return chunk;
                case "getBlockState": return chunk.getBlockState((BlockPos)args[0]);
                case "setBlockState": throw new AssertionError("Native ore must exercise its actual direct section writer");
            }
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            throw new UnsupportedOperationException("Unexpected native ore dependency: " + method);
        });
        var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), 16);
        var feature = new OreFeature(OreFeatureConfig.CODEC); var before = FeatureIsolation.Contribution.Before.capture(chunk);
        var writes = new GenerationWrites(); writes.register(chunk);
        assertTrue(writes.call(() -> feature.generate(new FeatureContext<>(Optional.empty(), world, null, Random.create(42), new BlockPos(8, 8, 8), config))));
        return FeatureIsolation.Contribution.between(before, chunk, writes.intents(chunk.getPos().toLong()));
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(registry, BiomeKeys.PLAINS, lookup.getOrThrow(BiomeKeys.PLAINS).value());
        Registry.register(registry, BiomeKeys.DESERT, lookup.getOrThrow(BiomeKeys.DESERT).value()); return registry;
    }
    private static ProtoChunk chunk(Registry<Biome> biomes, ChunkSection section) {
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new SimpleTickScheduler<>(), new SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
        chunk.setStatus(ChunkStatus.CARVERS); return chunk;
    }
    private static GenerationChunkSnapshot snapshot(ProtoChunk chunk, Registry<Biome> biomes) {
        return GenerationChunkSnapshot.capture(chunk, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
    }
    private static final class CountingSection extends ChunkSection {
        int paletteReads;
        CountingSection(Registry<Biome> biomes) {
            super(new PalettedContainer<>(Block.STATE_IDS, Blocks.STONE.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE), new ChunkSection(biomes).getBiomeContainer());
        }
        @Override public PalettedContainer<BlockState> getBlockStateContainer() { paletteReads++; return super.getBlockStateContainer(); }
    }
}
