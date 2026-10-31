package dev.kyoki.unbound.worldgen;

import java.util.Arrays;
import java.util.Objects;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSupplier;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.tick.SimpleTickScheduler;

/** One immutable empty-section template for private, full-height STARTS-only neighbors. */
final class GenerationHeaderSections {
    private final HeightLimitView height;
    private final Registry<Biome> biomes;
    private final ChunkSection[] template;

    GenerationHeaderSections(HeightLimitView height, Registry<Biome> biomes) {
        this.height = HeightLimitView.create(height.getBottomY(), height.getHeight());
        this.biomes = Objects.requireNonNull(biomes);
        template = new ChunkSection[this.height.countVerticalSections()];
        Arrays.fill(template, new ReadOnlyEmptySection(biomes));
    }

    ProtoChunk instantiate(ChunkPos pos, HeightLimitView expectedHeight, Registry<Biome> expectedBiomes) {
        if (expectedBiomes != biomes || expectedHeight.getBottomY() != height.getBottomY()
                || expectedHeight.getHeight() != height.getHeight())
            throw new IllegalArgumentException("STARTS header template belongs to another native band or biome registry");
        // Chunk:101-124 copies the array into a new native owner and does not fill supplied nonnull sections.
        return new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, template,
                new SimpleTickScheduler<>(), new SimpleTickScheduler<>(), height, biomes, null);
    }

    /** Internal palettes never escape; even callers requesting native mutable containers get private copies. */
    private static final class ReadOnlyEmptySection extends ChunkSection {
        private final Registry<Biome> biomes;

        ReadOnlyEmptySection(Registry<Biome> biomes) {
            // The native registry constructor creates uniform AIR/PLAINS and leaves all counts zero.
            super(biomes);
            this.biomes = biomes;
        }

        @Override public BlockState setBlockState(int x, int y, int z, BlockState state) { throw immutable(); }
        @Override public BlockState setBlockState(int x, int y, int z, BlockState state, boolean lock) { throw immutable(); }
        @Override public void lock() { throw immutable(); }
        @Override public void unlock() { throw immutable(); }
        @Override public void calculateCounts() { throw immutable(); }
        @Override public void readDataPacket(PacketByteBuf buf) { throw immutable(); }
        @Override public void readBiomePacket(PacketByteBuf buf) { throw immutable(); }
        @Override public void populateBiomes(BiomeSupplier source, MultiNoiseUtil.MultiNoiseSampler sampler, int x, int y, int z) { throw immutable(); }

        @Override public PalettedContainer<BlockState> getBlockStateContainer() {
            return new PalettedContainer<>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        }

        @Override public ReadableContainer<RegistryEntry<Biome>> getBiomeContainer() {
            return new PalettedContainer<>(biomes.getIndexedEntries(), biomes.entryOf(BiomeKeys.PLAINS), PalettedContainer.PaletteProvider.BIOME);
        }

        private static UnsupportedOperationException immutable() {
            return new UnsupportedOperationException("STARTS-only neighbor sections are immutable");
        }
    }
}
