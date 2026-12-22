package dev.kyoki.unbound.worldgen;

import java.util.concurrent.atomic.AtomicReferenceArray;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.util.collection.PaletteStorage;
import net.minecraft.world.chunk.PalettedContainer.DataProvider;
import net.minecraft.world.chunk.PalettedContainer.PaletteProvider;

/** Share only immutable descriptors. A palette, its resize listener and writable words always belong to the caller. */
public final class PaletteMetadata {
    private static final EmptyPaletteStorage BLOCKS = new EmptyPaletteStorage(4096);
    private static final EmptyPaletteStorage BIOMES = new EmptyPaletteStorage(64);
    private static final AtomicReferenceArray<DataProvider<?>> LOCAL = new AtomicReferenceArray<>(9);

    private PaletteMetadata() {}

    public static PaletteStorage storage(PaletteStorage storage) {
        if (storage.getClass() != EmptyPaletteStorage.class) return storage;
        // EmptyPaletteStorage holds only its size. Even vanilla copy() returns this.
        return switch (storage.getSize()) {
            case 4096 -> BLOCKS;
            case 64 -> BIOMES;
            default -> storage;
        };
    }

    public static DataProvider<?> configuration(DataProvider<?> config) {
        // The record contains only a stateless factory and a bit count. For each
        // native local width there is exactly one factory, independent of registry.
        int bits = config.bits();
        if (bits < 0 || bits >= LOCAL.length()) return config;
        var factory = bits == 0 ? PaletteProvider.SINGULAR : bits <= 4 ? PaletteProvider.ARRAY : PaletteProvider.BI_MAP;
        if (config.factory() != factory) return config;
        var cached = LOCAL.get(bits);
        if (cached != null) return cached;
        var previous = LOCAL.compareAndExchange(bits, null, config);
        return previous == null ? config : previous;
    }
}
