package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class GenerationPayloadCacheTest {
    private record Payload(String value, long bytes) { }

    @Test void byteAndEntryEvictionReplacementAndOversizeBypassKeepExactAccounting() {
        long budget = 2 * GenerationPayloadCache.entryBytes(10);
        var cache = new GenerationPayloadCache<Payload>(64, budget, Payload::bytes);
        var first = new Payload("first", 10); var second = new Payload("second", 10); var third = new Payload("third", 10);
        cache.put(1, first); cache.put(2, second); assertSame(first, cache.get(1)); cache.put(3, third);
        assertNull(cache.get(2)); assertSame(first, cache.get(1)); assertSame(third, cache.get(3));
        assertEquals(budget, cache.retainedBytes()); assertEquals(2, cache.size());
        var replacement = new Payload("replacement", 6); cache.put(1, replacement);
        assertSame(replacement, cache.get(1));
        assertEquals(GenerationPayloadCache.entryBytes(6) + GenerationPayloadCache.entryBytes(10), cache.retainedBytes());
        cache.put(4, new Payload("oversize", budget));
        assertNull(cache.get(4)); assertSame(replacement, cache.get(1)); assertSame(third, cache.get(3));
        cache.put(1, new Payload("oversize replacement", Long.MAX_VALUE));
        assertNull(cache.get(1)); assertEquals(1, cache.size()); assertEquals(GenerationPayloadCache.entryBytes(10), cache.retainedBytes());
        var countBound = new GenerationPayloadCache<Payload>(2, Long.MAX_VALUE, Payload::bytes);
        countBound.put(1, first); countBound.put(2, second); countBound.get(1); countBound.put(3, third);
        assertNull(countBound.get(2)); assertEquals(2, countBound.size());
        var disabled = new GenerationPayloadCache<Payload>(64, 0, Payload::bytes);
        disabled.put(1, first); assertNull(disabled.get(1)); assertEquals(0, disabled.retainedBytes());
    }

    @Test void concurrentStageMissesCoalesceWhileWeighingLeavesUnrelatedCacheWorkAvailable() throws Exception {
        var weighing = new CountDownLatch(1); var release = new CountDownLatch(1); var builds = new AtomicInteger();
        var first = new Payload("first", 16); long budget = 2 * GenerationPayloadCache.entryBytes(16);
        var cache = new GenerationPayloadCache<Payload>(64, budget, payload -> {
            if (payload == first) { weighing.countDown(); await(release); }
            return payload.bytes();
        });
        var work = new GenerationStageWork(); var workers = Executors.newFixedThreadPool(2);
        Supplier<Payload> build = () -> { builds.incrementAndGet(); return first; };
        try {
            var a = CompletableFuture.supplyAsync(() -> cached(cache, work, 1, build), workers);
            assertTrue(weighing.await(5, TimeUnit.SECONDS));
            var b = CompletableFuture.supplyAsync(() -> cached(cache, work, 1, build), workers);
            var independent = new Payload("independent", 16);
            cache.put(2, independent); assertSame(independent, cache.get(2));
            assertTrue(cache.retainedBytes() <= budget, "even during a blocked weighing operation, unrelated publication stays within budget");
            release.countDown();
            assertSame(first, a.get(5, TimeUnit.SECONDS)); assertSame(first, b.get(5, TimeUnit.SECONDS));
            assertEquals(1, builds.get()); assertEquals(0, work.inFlightCount());
            assertEquals(budget, cache.retainedBytes());
        } finally { release.countDown(); workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS)); }
    }

    @Test void independentEvictionsLeaveBothOwnersReadableUntilTheirSpillsFinish() throws Exception {
        var writing = new CountDownLatch(2); var release = new CountDownLatch(1);
        var first = new Payload("first", 16); var second = new Payload("second", 16);
        var third = new Payload("third", 16); var fourth = new Payload("fourth", 16);
        long budget = 2 * GenerationPayloadCache.entryBytes(16);
        var cache = new GenerationPayloadCache<Payload>(2, budget, Payload::bytes);
        cache.put(1, first, value -> { assertSame(first, value); writing.countDown(); await(release); });
        cache.put(2, second, value -> { assertSame(second, value); writing.countDown(); await(release); });
        assertEquals(2, writing.getCount(), "resident stages need no disk write");
        var workers = Executors.newFixedThreadPool(2);
        try {
            var a = CompletableFuture.runAsync(() -> cache.put(3, third), workers);
            var b = CompletableFuture.runAsync(() -> cache.put(4, fourth), workers);
            assertTrue(writing.await(5, TimeUnit.SECONDS), "independent owners may spill concurrently");
            assertSame(first, cache.get(1)); assertSame(second, cache.get(2));
            assertNull(cache.get(3)); assertNull(cache.get(4));
            assertEquals(budget, cache.retainedBytes());
            release.countDown();
            a.get(5, TimeUnit.SECONDS); b.get(5, TimeUnit.SECONDS);
            assertNull(cache.get(1)); assertNull(cache.get(2));
            assertSame(third, cache.get(3)); assertSame(fourth, cache.get(4));
            assertEquals(budget, cache.retainedBytes());
        } finally { release.countDown(); workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS)); }
    }

    @Test void startsWeightOwnsTheActualNativePieceNbtAndNeverChangesWithTheOriginalPiece() {
        var sampling = new WorldgenSampling(17); var biomes = biomes();
        var source = chunk(biomes, new CountedBiomes(biomes)); source.setStatus(ChunkStatus.STRUCTURE_STARTS);
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var empty = new GenerationRawSource.Starts(source, biomes, structures);
        var structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var piece = new DesertTempleGenerator(Random.create(19), source.getPos().getStartX(), source.getPos().getStartZ());
        var pieces = new StructurePiecesList(List.of(piece));
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, pieces));
        var populated = new GenerationRawSource.Starts(source, biomes, structures);
        long expectedNbt = StructureMetadata.retainedNbtBytes(pieces.toNbt(structures));
        assertTrue(populated.retainedBytes() >= empty.retainedBytes() + 128 + expectedNbt);
        long captured = populated.retainedBytes(); piece.translate(1000, 0, 0);
        assertEquals(captured, populated.retainedBytes());
        assertNotEquals(piece.getBoundingBox().getMinX(), populated.instantiate().getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinX());
        var cache = new GenerationPayloadCache<GenerationRawSource.Starts>(4096,
                GenerationPayloadCache.entryBytes(empty.retainedBytes()), GenerationRawSource.Starts::retainedBytes);
        cache.put(1, empty); cache.put(2, populated);
        assertSame(empty, cache.get(1)); assertNull(cache.get(2));
    }

    @Test void biomeWeightUsesPackedMetadataWithoutAnyAdditionalBiomeVoxelReads() {
        var biomes = biomes(); var uniform = new CountedBiomes(biomes); var varied = new CountedBiomes(biomes);
        var values = biomes.streamEntries().limit(12).toList();
        for (int i = 0; i < 64; i++) varied.swapUnsafe(i & 3, i >>> 4, (i >>> 2) & 3, values.get(i % values.size()));
        var a = chunk(biomes, uniform); var b = chunk(biomes, varied); a.setStatus(ChunkStatus.BIOMES); b.setStatus(ChunkStatus.BIOMES);
        var first = new GenerationRawSource.BiomeSnapshot(a); var second = new GenerationRawSource.BiomeSnapshot(b);
        assertEquals(64, uniform.reads); assertEquals(64, varied.reads);
        assertTrue(second.retainedBytes() > first.retainedBytes(), "the actual packed biome field contributes to retained bytes");
        long budget = GenerationPayloadCache.entryBytes(second.retainedBytes());
        var cache = new GenerationPayloadCache<GenerationRawSource.BiomeSnapshot>(64, budget, GenerationRawSource.BiomeSnapshot::retainedBytes);
        for (int i = 0; i < 128; i++) {
            cache.put(i, (i & 1) == 0 ? first : second);
            assertTrue(cache.retainedBytes() <= budget);
        }
        assertEquals(1, cache.size()); assertEquals(64, uniform.reads); assertEquals(64, varied.reads);
    }

    private static Payload cached(GenerationPayloadCache<Payload> cache, GenerationStageWork work, long key, Supplier<Payload> build) {
        var value = cache.get(key);
        if (value != null) return value;
        return work.get(GenerationStageWork.Stage.CARVERS, key, () -> {
            var present = cache.get(key); if (present != null) return present;
            var result = build.get(); cache.put(key, result); return result;
        });
    }

    private static void await(CountDownLatch latch) {
        try { if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Timed out waiting for cache fixture"); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
    }

    private static Registry<Biome> biomes() {
        var result = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(result, entry.registryKey(), entry.value()));
        return result;
    }

    private static ProtoChunk chunk(Registry<Biome> biomes, CountedBiomes palette) {
        var section = new ChunkSection(new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE), palette);
        return new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
    }

    private static final class CountedBiomes extends PalettedContainer<RegistryEntry<Biome>> {
        int reads;
        CountedBiomes(Registry<Biome> biomes) { super(biomes.getIndexedEntries(), biomes.entryOf(BiomeKeys.PLAINS), PaletteProvider.BIOME); }
        @Override public RegistryEntry<Biome> get(int x, int y, int z) { reads++; return super.get(x, y, z); }
    }
}
