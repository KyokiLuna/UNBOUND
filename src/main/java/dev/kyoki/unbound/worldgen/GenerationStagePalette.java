package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.util.collection.PaletteStorage;
import net.minecraft.world.chunk.IdListPalette;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;

/** Native palette layout for disposable stage data scoped to one runtime and registry lifetime. */
public final class GenerationStagePalette {
    private GenerationStagePalette() { }

    static NbtCompound encode(ReadableContainer<?> source) {
        return ((GenerationPaletteAccess<?>)source).unbound$encodeStagePalette();
    }

    /** Called on an immutable palette. Never acquire the native fail-fast container lock. */
    public static <T> NbtCompound encode(IndexedIterable<T> ids, PalettedContainer.Data<T> data) {
        var palette = data.palette();
        int[] entries = new int[palette instanceof IdListPalette<?> ? 0 : palette.getSize()];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = ids.getRawId(palette.get(i));
            if (entries[i] < 0) throw new IllegalArgumentException("Unregistered derived palette entry");
        }
        var nbt = new NbtCompound();
        nbt.putInt("bits", data.storage().getElementBits());
        nbt.putIntArray("entries", entries);
        nbt.putLongArray("words", data.storage().getData().clone());
        return nbt;
    }

    static <T> PalettedContainer<T> decode(NbtCompound nbt, IndexedIterable<T> ids, PalettedContainer.PaletteProvider provider) {
        if (!nbt.contains("bits", NbtElement.INT_TYPE) || !nbt.contains("entries", NbtElement.INT_ARRAY_TYPE)
                || !nbt.contains("words", NbtElement.LONG_ARRAY_TYPE))
            throw new IllegalArgumentException("Incomplete derived palette");
        int bits = nbt.getInt("bits");
        if (bits < 0 || bits > Integer.SIZE) throw new IllegalArgumentException("Invalid derived palette width");
        int[] entries = nbt.getIntArray("entries");
        boolean global = entries.length == 0;
        var globalConfig = provider.createDataProvider(ids, Integer.SIZE);
        var config = global ? globalConfig : provider.createDataProvider(ids, bits);
        if (config.bits() != bits || global != (config.factory() == globalConfig.factory())
                || entries.length > (1L << bits))
            throw new IllegalArgumentException("Invalid derived palette layout");

        int size = provider.getContainerSize();
        long[] words = nbt.getLongArray("words");
        int perWord = bits == 0 ? size : Long.SIZE / bits;
        if (words.length != (bits == 0 ? 0 : (size + perWord - 1) / perWord))
            throw new IllegalArgumentException("Invalid derived palette length");
        PaletteStorage storage = bits == 0 ? new EmptyPaletteStorage(size) : new PackedIntegerArray(bits, size, words.clone());
        var values = new ArrayList<T>(entries.length);
        for (int id : entries) values.add(requireId(ids, id));
        if (global) storage.forEach(id -> requireId(ids, id));
        else if (entries.length < (1L << bits)) storage.forEach(index -> {
            if (index < 0 || index >= entries.length) throw new IllegalArgumentException("Invalid derived palette index");
        });
        return new PalettedContainer<>(ids, provider, config, storage, values);
    }

    private static <T> T requireId(IndexedIterable<T> ids, int id) {
        T value = id < 0 ? null : ids.get(id);
        if (value == null) throw new IllegalArgumentException("Unknown derived palette entry " + id);
        return value;
    }
}
