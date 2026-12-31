package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;
import net.minecraft.block.Block;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.world.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

class NativePaletteEncodingTest {
    private static final PalettedContainer.PaletteProvider BLOCKS = PalettedContainer.PaletteProvider.BLOCK_STATE;
    private static final PalettedContainer.PaletteProvider BIOMES = PalettedContainer.PaletteProvider.BIOME;

    @Test void savedWordsMatchVanillaAcrossWidthsAndAfterPaletteContraction() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var states = StreamSupport.stream(Block.STATE_IDS.spliterator(), false).limit(257).toList();
        for (int count : new int[]{2, 16, 17, 32, 33, 64, 65, 128, 129, 256, 257})
            compare(Block.STATE_IDS, BLOCKS, states.subList(0, count), 4);
        var biomes = new SimpleRegistry<>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        var entries = biomes.streamEntries().limit(9).toList();
        for (int count = 2; count <= 9; count++)
            compare(biomes.getIndexedEntries(), BIOMES, entries.subList(0, count), 2);
    }

    private static <T> void compare(IndexedIterable<T> ids, PalettedContainer.PaletteProvider provider,
                                    List<? extends T> values, int edgeBits) {
        // The exact-class guard leaves this subclass on the vanilla implementation.
        var oracle = new PalettedContainer<T>(ids, values.get(0), provider) { };
        var subject = new PalettedContainer<T>(ids, values.get(0), provider);
        int mask = (1 << edgeBits) - 1;
        for (int count : new int[]{values.size(), Math.min(5, values.size()), 1}) {
            for (int i = 0; i < provider.getContainerSize(); i++) {
                int x = i & mask, y = i >>> (2 * edgeBits), z = (i >>> edgeBits) & mask;
                T value = values.get(values.size() - 1 - i % count);
                oracle.swapUnsafe(x, y, z, value);
                subject.swapUnsafe(x, y, z, value);
            }
            var expected = oracle.serialize(ids, provider);
            var actual = subject.serialize(ids, provider);
            // Consume the first stream only after a second serialization and a live mutation.
            subject.serialize(ids, provider).paletteEntries().clear();
            subject.swapUnsafe(0, 0, 0, values.get(0));
            assertEquals(expected.paletteEntries(), actual.paletteEntries());
            assertEquals(expected.storage().isPresent(), actual.storage().isPresent());
            assertArrayEquals(expected.storage().orElseGet(LongStream::empty).toArray(),
                    actual.storage().orElseGet(LongStream::empty).toArray());
        }
    }

    @Test void mixedBlockSerializationAvoidsPerSectionVoxelScratch() {
        WorldgenSampling.registries();
        if (!(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean allocation)
                || !allocation.isThreadAllocatedMemoryEnabled()) return;
        var states = StreamSupport.stream(Block.STATE_IDS.spliterator(), false).limit(33).toList();
        for (int count : new int[]{2, 33}) {
            var blocks = new PalettedContainer<>(Block.STATE_IDS, states.get(0), BLOCKS);
            for (int i = 0; i < 4096; i++)
                blocks.swapUnsafe(i & 15, i >>> 8, i >>> 4 & 15, states.get(i % count));
            long thread = Thread.currentThread().getId();
            for (int i = 0; i < 128; i++) blocks.serialize(Block.STATE_IDS, BLOCKS);
            long before = allocation.getThreadAllocatedBytes(thread);
            int total = 0;
            for (int i = 0; i < 128; i++) total += blocks.serialize(Block.STATE_IDS, BLOCKS).paletteEntries().size();
            long bytes = allocation.getThreadAllocatedBytes(thread) - before;
            assertEquals(128 * count, total);
            assertTrue(bytes < 128L * 4096 * Integer.BYTES, count + " states allocated " + bytes + " bytes");
        }
    }
}
