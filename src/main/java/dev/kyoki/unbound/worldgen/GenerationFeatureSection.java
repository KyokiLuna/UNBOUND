package dev.kyoki.unbound.worldgen;

import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeSupplier;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;

/** One worker-confined native feature view; immutable packed terrain is copied at its first write. */
final class GenerationFeatureSection extends ChunkSection {
    private final ChunkSection immutable;
    private final ReadableContainer<RegistryEntry<Biome>> biomes;
    private ChunkSection mutable;

    GenerationFeatureSection(ChunkSection immutable, Registry<Biome> registry) {
        // This constructor neither scans terrain nor calls calculateCounts. Its private AIR palette
        // supplies a per-owner native LockHelper for OreFeature's section-cache lock/unlock pair.
        super(registry);
        this.immutable = immutable;
        this.biomes = new GenerationFeatureBiomes(() -> current().getBiomeContainer());
    }

    private ChunkSection current() { return mutable == null ? immutable : mutable; }
    private ChunkSection writable() {
        if (mutable == null) mutable = GenerationChunkSnapshot.copySection(immutable);
        return mutable;
    }

    /** Untouched data is already sealed. A mutable palette may have escaped through a native accessor. */
    ChunkSection snapshotSection() {
        return mutable == null ? immutable : GenerationChunkSnapshot.copySection(mutable);
    }

    @Override public BlockState getBlockState(int x, int y, int z) { return current().getBlockState(x, y, z); }
    @Override public FluidState getFluidState(int x, int y, int z) { return current().getFluidState(x, y, z); }
    @Override public boolean isEmpty() { return current().isEmpty(); }
    @Override public boolean hasRandomTicks() { return current().hasRandomTicks(); }
    @Override public boolean hasRandomBlockTicks() { return current().hasRandomBlockTicks(); }
    @Override public boolean hasRandomFluidTicks() { return current().hasRandomFluidTicks(); }
    @Override public boolean hasAny(Predicate<BlockState> predicate) { return current().hasAny(predicate); }
    @Override public RegistryEntry<Biome> getBiome(int x, int y, int z) { return current().getBiome(x, y, z); }
    @Override public int getPacketSize() { return current().getPacketSize(); }
    @Override public ReadableContainer<RegistryEntry<Biome>> getBiomeContainer() { return biomes; }

    @Override public BlockState setBlockState(int x, int y, int z, BlockState state) { return setBlockState(x, y, z, state, true); }
    @Override public BlockState setBlockState(int x, int y, int z, BlockState state, boolean lock) {
        if (lock) lock();
        try {
            // Overrides do not run the base ChunkSection mixin. Record the registered wrapper,
            // while its private delegate remains unregistered and cannot create a second intent.
            GenerationWrites.record(this, x, y, z, state);
            return writable().setBlockState(x, y, z, state, false);
        } finally { if (lock) unlock(); }
    }

    // Native FEATURES never asks for a mutable block palette; any such escape must still be private.
    @Override public PalettedContainer<BlockState> getBlockStateContainer() { return writable().getBlockStateContainer(); }
    @Override public void calculateCounts() { writable().calculateCounts(); }
    @Override public void readDataPacket(PacketByteBuf buf) { writable().readDataPacket(buf); }
    @Override public void readBiomePacket(PacketByteBuf buf) { writable().readBiomePacket(buf); }
    @Override public void toPacket(PacketByteBuf buf) { writable().toPacket(buf); }
    @Override public void populateBiomes(BiomeSupplier source, MultiNoiseUtil.MultiNoiseSampler sampler, int x, int y, int z) {
        writable().populateBiomes(source, sampler, x, y, z);
    }
}
