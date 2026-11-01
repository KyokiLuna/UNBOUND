package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.TickPriority;
import org.junit.jupiter.api.Test;

class FeatureRecipeCacheTest {
    @Test void completedRecipeCenterOwnsPristineCarversAndUsesTheSameByteBudget() {
        var biomes = sourceBiomeRegistry();
        ProtoChunk source = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16), biomes, null);
        source.setStatus(net.minecraft.world.chunk.ChunkStatus.CARVERS);
        source.setBlockState(new BlockPos(1, 4, 1), Blocks.STONE.getDefaultState(), false);
        var center = GenerationChunkSnapshot.capture(source, biomes,
                new net.minecraft.structure.StructureContext(null, net.minecraft.registry.DynamicRegistryManager.EMPTY, null));
        var complete = new FeatureIsolation.Recipe(Map.of(), Map.of(), center);
        var withoutCenter = new FeatureIsolation.Recipe(Map.of(), Map.of());
        assertEquals(center.retainedBytes(), complete.retainedBytes() - withoutCenter.retainedBytes());
        long budget = FeatureIsolation.RecipeCache.entryBytes(complete);
        var cache = new FeatureIsolation.RecipeCache(4096, budget);
        cache.put(0, complete); assertSame(center, cache.center(0)); assertEquals(budget, cache.retainedBytes());
        var recipient = cache.center(0).featureView();
        recipient.setBlockState(new BlockPos(1, 4, 1), Blocks.GOLD_BLOCK.getDefaultState(), false);
        assertTrue(cache.center(0).instantiate().getBlockState(new BlockPos(1, 4, 1)).isOf(Blocks.STONE));
        assertThrows(IllegalArgumentException.class, () -> cache.put(1, complete));
        cache.metadata(1, Map::of);
        assertNull(cache.center(0)); assertNull(cache.center(1));
        assertTrue(cache.retainedBytes() <= budget, "metadata and pristine feature inputs share the existing budget");
    }

    @Test void metadataOnlyResultsNeverStandInForFullRecipesAndFullPublicationReplacesTheirEntry() {
        var cache = new FeatureIsolation.RecipeCache(4096, 32L << 20);
        var metadataBuilds = new AtomicInteger(); var fullBuilds = new AtomicInteger();
        var metadata = cache.metadata(7, () -> { metadataBuilds.incrementAndGet(); return Map.of(); });
        assertEquals(Map.of(), metadata); assertNull(cache.get(7)); assertNull(cache.center(7));
        assertSame(metadata, cache.metadata(7, () -> { fail("completed empty metadata must be reused"); return Map.of(); }));
        var full = cache.compute(7, () -> { fullBuilds.incrementAndGet(); return recipe(0); });
        assertSame(full, cache.get(7)); assertEquals(1, cache.size());
        assertEquals(FeatureIsolation.RecipeCache.entryBytes(full), cache.retainedBytes());
        assertSame(full.metadata(), cache.metadata(7, () -> { fail("full recipe already owns all metadata"); return Map.of(); }));
        assertSame(full, cache.compute(7, () -> { fail("metadata lookup cannot discard the full recipe"); return null; }));
        assertEquals(1, metadataBuilds.get()); assertEquals(1, fullBuilds.get());
    }

    @Test void metadataAndFullRecipesShareTheirExistingBudgetAndFailuresOrOversizeDoNotPoisonTheStage() {
        var full = recipe(0);
        long budget = FeatureIsolation.RecipeCache.entryBytes(full);
        var cache = new FeatureIsolation.RecipeCache(4096, budget);
        cache.metadata(1, Map::of); cache.metadata(2, Map::of);
        cache.put(3, full);
        assertEquals(1, cache.size()); assertEquals(budget, cache.retainedBytes());
        assertSame(full, cache.get(3));
        var retried = new AtomicInteger();
        var failure = new IllegalStateException("native metadata placement failed");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> cache.metadata(4, () -> { throw failure; })));
        cache.metadata(4, () -> { retried.incrementAndGet(); return Map.of(); });
        assertEquals(1, retried.get()); assertTrue(cache.retainedBytes() <= budget);
        var bypass = new FeatureIsolation.RecipeCache(4096, 0);
        for (int i = 0; i < 2; i++) bypass.metadata(0, () -> { retried.incrementAndGet(); return Map.of(); });
        assertEquals(3, retried.get()); assertEquals(0, bypass.size()); assertEquals(0, bypass.retainedBytes());
    }

    @Test void concurrentMetadataPublicationCannotReplaceACompletedFullRecipeOrHoldTheCacheMonitor() throws Exception {
        var cache = new FeatureIsolation.RecipeCache(4096, 32L << 20);
        var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var metadata = CompletableFuture.supplyAsync(() -> cache.metadata(9, () -> {
                started.countDown();
                try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
                return Map.of();
            }), workers);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            var full = CompletableFuture.supplyAsync(() -> cache.compute(9, () -> recipe(0)), workers).get(5, TimeUnit.SECONDS);
            assertFalse(metadata.isDone()); release.countDown(); metadata.get(5, TimeUnit.SECONDS);
            assertSame(full, cache.get(9)); assertEquals(1, cache.size());
            assertEquals(FeatureIsolation.RecipeCache.entryBytes(full), cache.retainedBytes());
        } finally { release.countDown(); workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS)); }
    }

    @Test void parallelOwnerRecipesRetainOrderedNativeChangesWithinTheSameByteBudget() throws Exception {
        var expected = recipe(7);
        long budget = 2 * FeatureIsolation.RecipeCache.entryBytes(expected);
        var cache = new FeatureIsolation.RecipeCache(4096, budget);
        var workers = Executors.newFixedThreadPool(4);
        try {
            var results = new ArrayList<CompletableFuture<FeatureIsolation.Recipe>>();
            for (int column = 0; column < 24; column++) {
                long key = column;
                results.add(CompletableFuture.supplyAsync(() -> cache.compute(key, () -> recipe(7)), workers));
            }
            for (var result : results) {
                var actual = result.get(5, TimeUnit.SECONDS).chunks().get(0L);
                var canonical = expected.chunks().get(0L);
                assertEquals(canonical.blocks(), actual.blocks());
                assertEquals(canonical.entities(), actual.entities());
                assertEquals(canonical.blockTicks(), actual.blockTicks());
                assertEquals(canonical.post(), actual.post());
            }
            assertTrue(cache.size() <= 2);
            assertTrue(cache.retainedBytes() <= budget);
        } finally {
            workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void byteBudgetEvictsLeastRecentlyUsedRecipesBeforeTheUnchangedCountLimit() {
        var first = recipe(0); var second = recipe(0); var third = recipe(0);
        long capacity = FeatureIsolation.RecipeCache.entryBytes(first) + FeatureIsolation.RecipeCache.entryBytes(second);
        var cache = new FeatureIsolation.RecipeCache(4096, capacity);
        cache.put(1, first); cache.put(2, second);
        assertSame(first, cache.get(1)); // Refresh first, making second the eviction candidate.
        cache.put(3, third);
        assertNull(cache.get(2)); assertSame(first, cache.get(1)); assertSame(third, cache.get(3));
        assertEquals(2, cache.size()); assertEquals(capacity, cache.retainedBytes());
        assertTrue(cache.size() < 4096, "byte weight, rather than the old entry count, caused eviction");
        cache.put(1, first);
        assertEquals(capacity, cache.retainedBytes(), "replacement subtracts its previous retained weight");
    }

    @Test void oversizedNativeNbtBypassesCachingWithoutDiscardingUnrelatedHotRecipes() {
        var small = recipe(0); var large = recipe(64 * 1024);
        long budget = FeatureIsolation.RecipeCache.entryBytes(small);
        assertTrue(FeatureIsolation.RecipeCache.entryBytes(large) > budget + 64 * 1024,
                "actual native NBT payload contributes to retained weight");
        var cache = new FeatureIsolation.RecipeCache(4096, budget);
        cache.put(1, small); cache.put(2, large);
        assertSame(small, cache.get(1)); assertNull(cache.get(2));
        assertEquals(1, cache.size()); assertEquals(budget, cache.retainedBytes());
        cache.put(1, large);
        assertNull(cache.get(1)); assertEquals(0, cache.size()); assertEquals(0, cache.retainedBytes());
    }

    @Test void rebuildingAnEvictedRecipePreservesNativeChangesQueuesAndExplicitRestoration() {
        var original = recipe(7);
        var cache = new FeatureIsolation.RecipeCache(4096, FeatureIsolation.RecipeCache.entryBytes(original));
        cache.put(1, original); cache.put(2, recipe(7));
        assertNull(cache.get(1));
        var rebuilt = recipe(7);
        var first = chunk(); var second = chunk();
        var restored = new BlockPos(1, 4, 1);
        first.setBlockState(restored, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        second.setBlockState(restored, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var a = original.chunks().get(0L); var b = rebuilt.chunks().get(0L);
        assertEquals(a.blocks(), b.blocks(), "the complete ordered owner intent survives reconstruction");
        a.apply(null, first); b.apply(null, second);
        assertTrue(first.getBlockState(restored).isOf(Blocks.STONE), "an explicit same-as-source restoration still overrides an earlier owner");
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var pos = new BlockPos(x, y, z);
            assertEquals(first.getBlockState(pos), second.getBlockState(pos));
        }
        var chest = new BlockPos(3, 4, 1);
        assertEquals(first.getPackedBlockEntityNbt(chest), second.getPackedBlockEntityNbt(chest));
        assertArrayEquals(new byte[7], second.getPackedBlockEntityNbt(chest).getByteArray("fixture_payload"));
        assertEquals(first.getEntities(), second.getEntities()); assertEquals(1, second.getEntities().size());
        assertEquals(first.getTickSchedulers().blocks().toNbt(0, block -> net.minecraft.registry.Registries.BLOCK.getId(block).toString()),
                second.getTickSchedulers().blocks().toNbt(0, block -> net.minecraft.registry.Registries.BLOCK.getId(block).toString()));
        assertEquals(1, second.getBlockTickScheduler().getTickCount());
        assertArrayEquals(first.getPostProcessingLists()[0].toShortArray(), second.getPostProcessingLists()[0].toShortArray());
        assertArrayEquals(new short[]{123}, second.getPostProcessingLists()[0].toShortArray());
    }

    @Test void structureFieldFootprintIncludesNestedNbtAndDeletedNames() {
        var before = new NbtCompound(); before.putString("deleted_fixture_field", "old");
        var after = new NbtCompound(); var nested = new NbtCompound(); nested.putByteArray("bytes", new byte[8192]); after.put("nested", nested);
        var populated = StructureMetadata.fields(before, after);
        var empty = StructureMetadata.fields(new NbtCompound(), new NbtCompound());
        assertTrue(populated.retainedBytes() > empty.retainedBytes() + 8192);
        var target = before.copy(); populated.apply(target);
        assertFalse(target.contains("deleted_fixture_field"));
        assertEquals(after, target, "memory accounting does not change the native metadata patch");
    }

    private static FeatureIsolation.Recipe recipe(int payloadBytes) {
        var before = chunk(); var after = chunk();
        var restored = new BlockPos(1, 4, 1); var ore = new BlockPos(2, 4, 1); var chest = new BlockPos(3, 4, 1);
        before.setBlockState(restored, Blocks.STONE.getDefaultState(), false);
        after.setBlockState(restored, Blocks.STONE.getDefaultState(), false);
        after.setBlockState(ore, Blocks.IRON_ORE.getDefaultState(), false);
        after.setBlockState(chest, Blocks.CHEST.getDefaultState(), false);
        var nbt = new NbtCompound(); nbt.putString("id", "DUMMY"); nbt.putInt("x", 3); nbt.putInt("y", 4); nbt.putInt("z", 1);
        nbt.putByteArray("fixture_payload", new byte[payloadBytes]); after.addPendingBlockEntityNbt(nbt);
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.putString("fixture", "complete entity NBT"); after.addEntity(entity);
        after.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.CHEST, chest, 23, TickPriority.HIGH, 0));
        Chunk.getList(after.getPostProcessingLists(), 0).add((short)123);
        var intent = new LinkedHashMap<BlockPos, net.minecraft.block.BlockState>();
        intent.put(restored, Blocks.STONE.getDefaultState()); intent.put(ore, Blocks.IRON_ORE.getDefaultState()); intent.put(chest, Blocks.CHEST.getDefaultState());
        return new FeatureIsolation.Recipe(Map.of(0L, FeatureIsolation.Contribution.between(before, after, intent)), Map.of());
    }
    private static ProtoChunk chunk() {
        return new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16), sourceBiomeRegistry(), null);
    }
    private static SimpleRegistry<Biome> sourceBiomeRegistry() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(registry, BiomeKeys.PLAINS, lookup.getOrThrow(BiomeKeys.PLAINS).value());
        return registry;
    }
}
