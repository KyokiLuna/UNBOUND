package dev.kyoki.unbound.worldgen;

import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;

/** Native feature indexing reads shared biomes without exposing the immutable source's mutable palette. */
final class GenerationFeatureBiomes implements ReadableContainer<RegistryEntry<Biome>> {
    private final Supplier<ReadableContainer<RegistryEntry<Biome>>> source;
    GenerationFeatureBiomes(Supplier<ReadableContainer<RegistryEntry<Biome>>> source) { this.source = source; }
    @Override public RegistryEntry<Biome> get(int x, int y, int z) { return source.get().get(x, y, z); }
    @Override public void forEachValue(Consumer<RegistryEntry<Biome>> action) { source.get().forEachValue(action); }
    @Override public int getPacketSize() { return source.get().getPacketSize(); }
    @Override public boolean hasAny(Predicate<RegistryEntry<Biome>> predicate) { return source.get().hasAny(predicate); }
    @Override public void count(PalettedContainer.Counter<RegistryEntry<Biome>> counter) { source.get().count(counter); }
    // Vanilla slice() creates a new uniform palette using the first entry; it shares no mutable data.
    @Override public PalettedContainer<RegistryEntry<Biome>> slice() { return source.get().slice(); }
    // Native serialization acquires LockHelper, which is a misuse detector rather than a read lock.
    // Give these uncommon callers a private palette instead of locking the shared immutable source.
    @Override public void writePacket(PacketByteBuf buf) { independent().writePacket(buf); }
    @Override public Serialized<RegistryEntry<Biome>> serialize(IndexedIterable<RegistryEntry<Biome>> ids, PalettedContainer.PaletteProvider provider) {
        return independent().serialize(ids, provider);
    }
    @SuppressWarnings("unchecked")
    private PalettedContainer<RegistryEntry<Biome>> independent() {
        var current = source.get();
        if (current instanceof GenerationPaletteAccess<?> nativePalette)
            return ((GenerationPaletteAccess<RegistryEntry<Biome>>)nativePalette).unbound$independentCopy();
        var copy = current.slice();
        for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
            copy.swapUnsafe(x, y, z, current.get(x, y, z));
        return copy;
    }
}
