package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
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

    private static final class CountedBlocks extends PalettedContainer<BlockState> {
        int reads;
        CountedBlocks() { super(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PaletteProvider.BLOCK_STATE); }
        @Override public BlockState get(int x, int y, int z) { reads++; return super.get(x, y, z); }
    }
}
