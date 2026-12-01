package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Optional;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.chunk.ArrayPalette;
import net.minecraft.world.chunk.BiMapPalette;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.SingularPalette;

/** Writes the vanilla section format from native local palettes without an integer array per voxel. */
public final class NativePaletteEncoding {
    private NativePaletteEncoding() { }

    public static boolean supports(PalettedContainer.PaletteProvider provider, PalettedContainer.Data<?> data) {
        if (provider != PalettedContainer.PaletteProvider.BLOCK_STATE && provider != PalettedContainer.PaletteProvider.BIOME) return false;
        var storage = data.storage(); var palette = data.palette().getClass();
        if (storage.getClass() == EmptyPaletteStorage.class)
            return palette == SingularPalette.class && storage.getSize() == provider.getContainerSize();
        if (storage.getClass() != PackedIntegerArray.class || storage.getSize() != provider.getContainerSize()) return false;
        int bits = storage.getElementBits();
        return provider == PalettedContainer.PaletteProvider.BLOCK_STATE
                ? (bits == 4 && palette == ArrayPalette.class) || (bits >= 5 && bits <= 8 && palette == BiMapPalette.class)
                : bits >= 1 && bits <= 3 && palette == ArrayPalette.class;
    }

    /** The native caller owns the container's guard for the entire read. */
    public static <T> ReadableContainer.Serialized<T> encode(IndexedIterable<T> ids, PalettedContainer.PaletteProvider provider,
            PalettedContainer.Data<T> data) {
        var palette = data.palette();
        if (data.storage().getClass() == EmptyPaletteStorage.class) {
            var entries = new ArrayList<T>(1);
            entries.add(palette.get(0));
            return new ReadableContainer.Serialized<>(entries, Optional.empty());
        }

        var source = (PackedIntegerArray)data.storage();
        int size = source.getSize(), bits = source.getElementBits();
        int cellsPerWord = Long.SIZE / bits, mask = (1 << bits) - 1;
        int[] mapped = new int[1 << bits];
        Arrays.fill(mapped, -1);
        var entries = new ArrayList<T>(palette.getSize());
        var byValue = new IdentityHashMap<T, Integer>(palette.getSize());
        int remaining = size;
        // Native BiMapPalette assigns serialized IDs in order of first occurrence, by identity.
        for (long word : source.getData()) {
            int count = Math.min(remaining, cellsPerWord);
            remaining -= count;
            for (int i = 0; i < count; i++, word >>>= bits) {
                int id = (int)word & mask;
                if (mapped[id] >= 0) continue;
                T entry = palette.get(id);
                Integer existing = byValue.putIfAbsent(entry, entries.size());
                mapped[id] = existing == null ? entries.size() : existing;
                if (existing == null) entries.add(entry);
            }
        }
        if (entries.size() == 1) return new ReadableContainer.Serialized<>(entries, Optional.empty());
        int packedBits = provider.createDataProvider(ids, MathHelper.ceilLog2(entries.size())).bits();
        int packedCellsPerWord = Long.SIZE / packedBits;
        long[] packed = new long[MathHelper.ceilDiv(size, packedCellsPerWord)];
        int out = 0, shift = 0;
        remaining = size;
        for (long word : source.getData()) {
            int count = Math.min(remaining, cellsPerWord);
            remaining -= count;
            for (int i = 0; i < count; i++, word >>>= bits) {
                packed[out] |= (long)mapped[(int)word & mask] << shift;
                shift += packedBits;
                if (shift == packedCellsPerWord * packedBits) { out++; shift = 0; }
            }
        }
        return new ReadableContainer.Serialized<>(entries, Optional.of(Arrays.stream(packed)));
    }
}
