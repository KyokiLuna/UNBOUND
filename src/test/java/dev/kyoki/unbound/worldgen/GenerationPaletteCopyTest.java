package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.StreamSupport;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

class GenerationPaletteCopyTest {
    @Test void fourBitRowsSelectExactEmitterAndLightPositionsAcrossPaletteChanges() {
        WorldgenSampling.registries();
        var blocks = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                PalettedContainer.PaletteProvider.BLOCK_STATE);
        var light = new net.minecraft.world.chunk.ChunkNibbleArray();
        long[] rows = new long[256];
        var values = StreamSupport.stream(Block.STATE_IDS.spliterator(), false)
                .filter(s -> s != Blocks.AIR.getDefaultState() && s.getLuminance() == 0).limit(16).toList();
        var random = new java.util.Random(956);
        assertFalse(BlockLightCandidates.emitters(blocks, rows));
        for (int size = 2; size <= 16; size++) {
            var added = size == 2 ? Blocks.MAGMA_BLOCK.getDefaultState()
                    : size == 16 ? Blocks.LAVA.getDefaultState() : values.get(size - 1);
            for (int i = 0; i < 4096; i++) {
                int x = i & 15, y = i >>> 8, z = i >>> 4 & 15;
                if (i == 4095 || random.nextInt(size) == 0) blocks.swapUnsafe(x, y, z, added);
                light.set(x, y, z, random.nextBoolean() ? 0 : random.nextInt(16));
            }
            assertTrue(BlockLightCandidates.emitters(blocks, rows));
            for (int row = 0; row < 256; row++) {
                int y = row >>> 4, z = row & 15;
                long positive = BlockLightCandidates.positive(light.asByteArray(), row);
                for (int x = 0; x < 16; x++) {
                    long bit = 1L << (x * 4);
                    assertEquals(blocks.get(x, y, z).getLuminance() != 0, (rows[row] & bit) != 0);
                    assertEquals(light.get(x, y, z) != 0, (positive & bit) != 0);
                }
            }
        }
        blocks.swapUnsafe(0, 0, 0, values.get(0));
        assertFalse(BlockLightCandidates.emitters(blocks, rows));
        assertFalse(BlockLightCandidates.emitters(new CountedBlocks(), rows));
    }

    @Test void packedCopiesVisitNoVoxelsAndKeepEveryResizeListenerWithItsNewOwner() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        var values = StreamSupport.stream(Block.STATE_IDS.spliterator(), false).limit(400).toList();
        for (int size : new int[]{1, 2, 16, 17, 256, 257}) {
            var blocks = new CountedBlocks();
            for (int i = 0; i < size; i++) blocks.swapUnsafe(i & 15, i >>> 8, (i >>> 4) & 15, values.get(i));
            var original = new ChunkSection(blocks, new ChunkSection(biomes).getBiomeContainer());
            var first = GenerationChunkSnapshot.copySections(new ChunkSection[]{original})[0];
            var second = GenerationChunkSnapshot.copySections(new ChunkSection[]{original})[0];
            assertEquals(0, blocks.reads, "copy palette entries and packed words, not all4096 block voxels; palette size=" + size);
            for (int i = 0; i < size; i++) {
                assertEquals(values.get(i), first.getBlockState(i & 15, i >>> 8, (i >>> 4) & 15));
                assertEquals(values.get(i), second.getBlockState(i & 15, i >>> 8, (i >>> 4) & 15));
            }
            for (int i = 0; i < values.size(); i++) first.setBlockState(i & 15, 15, (i >>> 4) & 15, values.get(i), false);
            assertEquals(Blocks.AIR.getDefaultState(), original.getBlockState(15, 15, 15));
            assertEquals(Blocks.AIR.getDefaultState(), second.getBlockState(15, 15, 15));
            var entries = biomes.streamEntries().limit(12).toList();
            @SuppressWarnings("unchecked") var firstBiomes = (PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>)first.getBiomeContainer();
            for (int i = 0; i < entries.size(); i++) firstBiomes.swapUnsafe(i & 3, i >>> 4, (i >>> 2) & 3, entries.get(i));
            assertEquals(original.getBiome(0, 0, 1), second.getBiome(0, 0, 1));
        }
    }

    @Test void denseLocalCountsMatchNativeForEveryLocalWidthAndLeaveGlobalOrUniformToNative() {
        WorldgenSampling.registries();
        var values = StreamSupport.stream(Block.STATE_IDS.spliterator(), false)
                .filter(state -> state != Blocks.AIR.getDefaultState()).limit(256).toList();
        for (int size : new int[]{1, 2, 16, 17, 33, 65, 129, 256, 257}) {
            var blocks = new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(),
                    PalettedContainer.PaletteProvider.BLOCK_STATE);
            for (int i = 0; i < 4095 && size > 1; i++) {
                blocks.swapUnsafe(i & 15, i >>> 8, (i >>> 4) & 15, values.get(i % (size - 1)));
            }
            var expected = new HashMap<BlockState, Integer>();
            var actual = new HashMap<BlockState, Integer>();
            blocks.count(expected::put);
            @SuppressWarnings("unchecked")
            var access = (GenerationPaletteAccess<BlockState>)blocks;
            boolean counted = access.unbound$countLocal(actual::put);
            assertEquals(size > 1 && size <= 256, counted, "palette size " + size);
            if (counted) assertEquals(expected, actual, "palette size " + size);
            else assertTrue(actual.isEmpty());
        }
    }

    @Test void serializingUniformBlockSectionsDoesNotAllocateAVoxelIndexArray() {
        WorldgenSampling.registries();
        var management = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(management instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemoryEnabled()) return;
        var provider = PalettedContainer.PaletteProvider.BLOCK_STATE;
        var state = Blocks.AIR.getDefaultState();
        var blocks = new PalettedContainer<>(Block.STATE_IDS, state, provider);
        int size = 0;
        for (int i = 0; i < 64; i++) size += blocks.serialize(Block.STATE_IDS, provider).paletteEntries().size();
        long thread = Thread.currentThread().getId(), before = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 64; i++) size += blocks.serialize(Block.STATE_IDS, provider).paletteEntries().size();
        long bytes = allocation.getThreadAllocatedBytes(thread) - before;
        assertEquals(128, size);
        assertTrue(bytes < 64L * 4096 * Integer.BYTES, "uniform native serialization allocated " + bytes + " bytes");
    }

    @Test void uniformBlockAndBiomeEncodingMatchVanillaAndOwnTheirEntries() {
        var registries = WorldgenSampling.registries();
        for (var state : List.of(Blocks.AIR.getDefaultState(), Blocks.DEEPSLATE.getDefaultState())) {
            assertUniformEncoding(Block.STATE_IDS, state, PalettedContainer.PaletteProvider.BLOCK_STATE);
        }
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        var key = net.minecraft.world.biome.BiomeKeys.PLAINS;
        Registry.register(biomes, key, registries.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(key).value());
        assertUniformEncoding(biomes.getIndexedEntries(), biomes.entryOf(key), PalettedContainer.PaletteProvider.BIOME);
    }

    private static <T> void assertUniformEncoding(net.minecraft.util.collection.IndexedIterable<T> ids, T value,
            PalettedContainer.PaletteProvider provider) {
        var actual = new PalettedContainer<>(ids, value, provider);
        // Subclasses still invoke the unmodified native serializer.
        var oracle = new PalettedContainer<>(ids, value, provider) { };
        var encoded = actual.serialize(ids, provider);
        assertEquals(oracle.serialize(ids, provider), encoded);
        encoded.paletteEntries().clear();
        assertEquals(List.of(value), actual.serialize(ids, provider).paletteEntries());
    }

    @Test void concurrentImmutableReadersCopyWithoutTakingTheNativeExclusiveGuard() throws Exception {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        var values = StreamSupport.stream(Block.STATE_IDS.spliterator(), false).limit(400).toList();
        var readers = Executors.newFixedThreadPool(2);
        try {
            for (int size : new int[]{1, 17, 257}) {
                var blocks = new ReadGuardBlocks();
                for (int i = 0; i < size; i++) blocks.swapUnsafe(i & 15, i >>> 8, (i >>> 4) & 15, values.get(i));
                var original = new ChunkSection(blocks, new ChunkSection(biomes).getBiomeContainer());
                var start = new CountDownLatch(1);
                var firstWork = readers.submit(() -> { assertTrue(start.await(5, TimeUnit.SECONDS)); return GenerationChunkSnapshot.copySections(new ChunkSection[]{original})[0]; });
                var secondWork = readers.submit(() -> { assertTrue(start.await(5, TimeUnit.SECONDS)); return GenerationChunkSnapshot.copySections(new ChunkSection[]{original})[0]; });
                start.countDown();
                var first = firstWork.get(5, TimeUnit.SECONDS);
                var second = secondWork.get(5, TimeUnit.SECONDS);
                assertEquals(0, blocks.exclusiveAccess.get(), "immutable copies must not enter native's fail-fast exclusive guard");
                for (int i = 0; i < size; i++) {
                    assertEquals(values.get(i), first.getBlockState(i & 15, i >>> 8, (i >>> 4) & 15));
                    assertEquals(values.get(i), second.getBlockState(i & 15, i >>> 8, (i >>> 4) & 15));
                }
                for (int i = 0; i < values.size(); i++) first.setBlockState(i & 15, 15, (i >>> 4) & 15, values.get(i), false);
                assertEquals(Blocks.AIR.getDefaultState(), original.getBlockState(15, 15, 15));
                assertEquals(Blocks.AIR.getDefaultState(), second.getBlockState(15, 15, 15));
            }
        } finally {
            readers.shutdownNow();
            assertTrue(readers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static final class CountedBlocks extends PalettedContainer<BlockState> {
        int reads;
        CountedBlocks() { super(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PaletteProvider.BLOCK_STATE); }
        @Override public BlockState get(int x, int y, int z) { reads++; return super.get(x, y, z); }
    }

    private static final class ReadGuardBlocks extends PalettedContainer<BlockState> {
        final AtomicInteger exclusiveAccess = new AtomicInteger();
        ReadGuardBlocks() { super(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PaletteProvider.BLOCK_STATE); }
        @Override public void lock() { exclusiveAccess.incrementAndGet(); throw new AssertionError("Immutable source copy entered LockHelper"); }
        @Override public void unlock() { throw new AssertionError("Immutable source copy entered LockHelper"); }
    }
}
