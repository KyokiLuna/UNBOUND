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
        var cache = new GenerationPayloadCache<Long, Payload>(64, budget, Payload::bytes);
        var first = new Payload("first", 10); var second = new Payload("second", 10); var third = new Payload("third", 10);
        cache.put(1L, first); cache.put(2L, second); assertSame(first, cache.get(1L)); cache.put(3L, third);
        assertNull(cache.get(2L)); assertSame(first, cache.get(1L)); assertSame(third, cache.get(3L));
        assertEquals(budget, cache.retainedBytes()); assertEquals(2, cache.size());
        var replacement = new Payload("replacement", 6); cache.put(1L, replacement);
        assertSame(replacement, cache.get(1L));
        assertEquals(GenerationPayloadCache.entryBytes(6) + GenerationPayloadCache.entryBytes(10), cache.retainedBytes());
        cache.put(4L, new Payload("oversize", budget));
        assertNull(cache.get(4L)); assertSame(replacement, cache.get(1L)); assertSame(third, cache.get(3L));
        cache.put(1L, new Payload("oversize replacement", Long.MAX_VALUE));
        assertNull(cache.get(1L)); assertEquals(1, cache.size()); assertEquals(GenerationPayloadCache.entryBytes(10), cache.retainedBytes());
        var countBound = new GenerationPayloadCache<Long, Payload>(2, Long.MAX_VALUE, Payload::bytes);
        countBound.put(1L, first); countBound.put(2L, second); countBound.get(1L); countBound.put(3L, third);
        assertNull(countBound.get(2L)); assertEquals(2, countBound.size());
        var disabled = new GenerationPayloadCache<Long, Payload>(64, 0, Payload::bytes);
        disabled.put(1L, first); assertNull(disabled.get(1L)); assertEquals(0, disabled.retainedBytes());
    }

    @Test void protectedAdmissionKeepsSixtyFourActiveUnbackedResultsAtTheEntryLimit() {
        Object pins = new Object();
        var cache = new GenerationPayloadCache<Long, Payload>(64, Long.MAX_VALUE, payload -> {
            assertFalse(Thread.holdsLock(pins), "payload weighing runs before acquiring demand pins");
            return payload.bytes();
        });
        var first = new Payload("first", 1);
        var incoming = new Payload("incoming", 1);
        long firstBytes = cache.accountedBytes(first);
        long incomingBytes = cache.accountedBytes(incoming);

        synchronized (pins) {
            java.util.function.Predicate<Long> allActive = key -> {
                assertTrue(Thread.holdsLock(pins));
                return true;
            };
            for (long key = 0; key < 64; key++) assertTrue(cache.tryAdmit(key, first, firstBytes, allActive, false));
            assertFalse(cache.tryAdmit(64L, incoming, incomingBytes, allActive, false));
            assertEquals(64, cache.size());
            assertEquals(64 * firstBytes, cache.retainedBytes());
            assertNull(cache.get(64L));

            // One retired root no longer protects key 0. All other entries remain needed.
            assertTrue(cache.tryAdmit(64L, incoming, incomingBytes, key -> key != 0, false));
            assertNull(cache.get(0L));
            assertSame(incoming, cache.get(64L));
            for (long key = 1; key < 64; key++) assertSame(first, cache.get(key));
            assertEquals(64 * firstBytes, cache.retainedBytes());
        }
    }

    @Test void rejectedByteAdmissionKeepsEvenEligibleVictimsAndLruOrder() {
        var first = new Payload("backed", 20);
        var pinned = new Payload("pinned", 80);
        var third = new Payload("retirable", 10);
        var large = new Payload("large", 300);
        var small = new Payload("small", 10);
        long budget = GenerationPayloadCache.entryBytes(20) + GenerationPayloadCache.entryBytes(80)
                + GenerationPayloadCache.entryBytes(10);
        var cache = new GenerationPayloadCache<Long, Payload>(3, budget, Payload::bytes);
        Object pins = new Object();
        long firstBytes = cache.accountedBytes(first);
        long pinnedBytes = cache.accountedBytes(pinned);
        long thirdBytes = cache.accountedBytes(third);
        long largeBytes = cache.accountedBytes(large);
        long smallBytes = cache.accountedBytes(small);

        synchronized (pins) {
            assertTrue(cache.tryAdmit(1L, first, firstBytes, key -> true, true));
            assertTrue(cache.tryAdmit(2L, pinned, pinnedBytes, key -> true, false));
            assertTrue(cache.tryAdmit(3L, third, thirdBytes, key -> true, false));
            // Even evicting the backed value cannot make enough room.
            assertFalse(cache.tryAdmit(4L, large, largeBytes, key -> true, false));
            assertEquals(3, cache.size());
            assertEquals(budget, cache.retainedBytes());
            assertNull(cache.get(4L));

            // Both now qualify. Removing the oldest proves the failed plan did not
            // move or remove its backed victim, or displace any protected value.
            assertTrue(cache.tryAdmit(5L, small, smallBytes, key -> key == 2, false));
            assertNull(cache.get(1L));
            assertSame(pinned, cache.get(2L));
            assertSame(third, cache.get(3L));
            assertSame(small, cache.get(5L));
            assertEquals(budget - 10, cache.retainedBytes());
        }
    }

    @Test void backedIncomingStillRespectsPinsAndOversizedReplacementKeepsTheOldValue() {
        var resident = new Payload("resident", 20);
        var backed = new Payload("backed", 20);
        long budget = GenerationPayloadCache.entryBytes(20);
        var cache = new GenerationPayloadCache<Long, Payload>(1, budget, Payload::bytes);
        Object pins = new Object();
        var oversized = new Payload("oversized", Long.MAX_VALUE);
        long residentBytes = cache.accountedBytes(resident);
        long backedBytes = cache.accountedBytes(backed);
        long oversizedBytes = cache.accountedBytes(oversized);

        synchronized (pins) {
            assertTrue(cache.tryAdmit(-1L, resident, residentBytes, key -> true, false));
            assertFalse(cache.tryAdmit(2L, backed, backedBytes, key -> true, true));
            assertFalse(cache.tryAdmit(-1L, oversized, oversizedBytes, key -> false, true));
            assertSame(resident, cache.get(-1L));
            assertEquals(budget, cache.retainedBytes());

            assertTrue(cache.tryAdmit(2L, backed, backedBytes, key -> false, true));
            assertNull(cache.get(-1L));
            assertEquals(budget, cache.retainedBytes());
        }
    }

    @Test void concurrentStageMissesCoalesceWhileWeighingLeavesUnrelatedCacheWorkAvailable() throws Exception {
        var weighing = new CountDownLatch(1); var release = new CountDownLatch(1); var builds = new AtomicInteger();
        var first = new Payload("first", 16); long budget = 2 * GenerationPayloadCache.entryBytes(16);
        var cache = new GenerationPayloadCache<Long, Payload>(64, budget, payload -> {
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
            cache.put(2L, independent); assertSame(independent, cache.get(2L));
            assertTrue(cache.retainedBytes() <= budget, "even during a blocked weighing operation, unrelated publication stays within budget");
            release.countDown();
            assertSame(first, a.get(5, TimeUnit.SECONDS)); assertSame(first, b.get(5, TimeUnit.SECONDS));
            assertEquals(1, builds.get()); assertEquals(0, work.inFlightCount());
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
        var cache = new GenerationPayloadCache<Long, GenerationRawSource.Starts>(4096,
                GenerationPayloadCache.entryBytes(empty.retainedBytes()), GenerationRawSource.Starts::retainedBytes);
        cache.put(1L, empty); cache.put(2L, populated);
        assertSame(empty, cache.get(1L)); assertNull(cache.get(2L));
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
        var cache = new GenerationPayloadCache<Long, GenerationRawSource.BiomeSnapshot>(64, budget, GenerationRawSource.BiomeSnapshot::retainedBytes);
        for (int i = 0; i < 128; i++) {
            cache.put((long)i, (i & 1) == 0 ? first : second);
            assertTrue(cache.retainedBytes() <= budget);
        }
        assertEquals(1, cache.size()); assertEquals(64, uniform.reads); assertEquals(64, varied.reads);
    }

    private static Payload cached(GenerationPayloadCache<Long, Payload> cache, GenerationStageWork work, long key, Supplier<Payload> build) {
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
