package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.world.chunk.ArrayPalette;
import net.minecraft.world.chunk.BiMapPalette;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.SingularPalette;

/** Saves native section palettes in vanilla first-use order under the container guard. */
public final class NativePaletteEncoding {
    private NativePaletteEncoding() { }

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    public static boolean supports(PalettedContainer.PaletteProvider provider, PalettedContainer.Data<?> data) {
        boolean blocks = provider == PalettedContainer.PaletteProvider.BLOCK_STATE;
        if (!blocks && provider != PalettedContainer.PaletteProvider.BIOME) return false;
        var storage = data.storage();
        if (storage.getSize() != provider.getContainerSize()) return false;
        var palette = data.palette().getClass();
        if (palette == SingularPalette.class) return storage.getClass() == EmptyPaletteStorage.class;
        if (storage.getClass() != PackedIntegerArray.class && !(storage instanceof SectionWordStorage)) return false;
        int bits = storage.getElementBits();
        if (!blocks) return palette == ArrayPalette.class && bits >= 1 && bits <= 3;
        return bits == 4 ? palette == ArrayPalette.class : bits >= 5 && bits <= 8 && palette == BiMapPalette.class;
    }

    public static <T> ReadableContainer.Serialized<T> encode(PalettedContainer.PaletteProvider provider,
                                                            PalettedContainer.Data<T> data) {
        if (data.palette().getClass() == SingularPalette.class) {
            var entries = new ArrayList<T>(1);
            entries.add(data.palette().get(0));
            return new ReadableContainer.Serialized<>(entries, Optional.empty());
        }
        var scratch = SCRATCH.get();
        // A nested mod hook must not overwrite an outer serialization on this thread.
        if (scratch.busy) scratch = new Scratch();
        scratch.busy = true;
        try {
            return scratch.encode(provider, data);
        } finally {
            scratch.busy = false;
        }
    }

    /** Only primitive working space survives a save. Neither packed output nor entries alias it. */
    private static final class Scratch {
        private final int[] indices = new int[4096];
        private final int[] remap = new int[256];
        private boolean busy;

        <T> ReadableContainer.Serialized<T> encode(PalettedContainer.PaletteProvider provider,
                                                  PalettedContainer.Data<T> data) {
            var storage = data.storage();
            storage.writePaletteIndices(indices);
            Arrays.fill(remap, 0, 1 << storage.getElementBits(), -1);
            var entries = new ArrayList<T>(data.palette().getSize());
            int size = storage.getSize();
            for (int i = 0; i < size; i++) {
                int id = indices[i];
                int mapped = remap[id];
                if (mapped < 0) {
                    T value = data.palette().get(id);
                    // Decoded palettes may contain the same object at multiple indices.
                    // BiMapPalette.index compares by identity, not equals.
                    mapped = 0;
                    while (mapped < entries.size() && entries.get(mapped) != value) mapped++;
                    if (mapped == entries.size()) entries.add(value);
                    remap[id] = mapped;
                }
                indices[i] = mapped;
            }
            if (entries.size() == 1) return new ReadableContainer.Serialized<>(entries, Optional.empty());
            // Native local widths start at four bits for blocks and one for biomes.
            int bits = Integer.SIZE - Integer.numberOfLeadingZeros(entries.size() - 1);
            if (provider == PalettedContainer.PaletteProvider.BLOCK_STATE) bits = Math.max(4, bits);
            var packed = new PackedIntegerArray(bits, size, indices);
            return new ReadableContainer.Serialized<>(entries, Optional.of(Arrays.stream(packed.getData())));
        }
    }
}
