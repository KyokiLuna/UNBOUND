package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.util.collection.PaletteStorage;
import net.minecraft.world.chunk.ArrayPalette;
import net.minecraft.world.chunk.IdListPalette;
import net.minecraft.world.chunk.PalettedContainer;

/** Copies packed words and palette entries without visiting every block in a section. */
public final class GenerationPaletteCopies {
    private GenerationPaletteCopies() { }

    public static <T> PaletteStorage compactIndices(IndexedIterable<T> ids,
            PalettedContainer.PaletteProvider provider, PalettedContainer.Data<T> data) {
        if (provider != PalettedContainer.PaletteProvider.BLOCK_STATE || ids != Block.STATE_IDS
                || data.palette().getClass() != ArrayPalette.class) return data.storage();
        return SectionWordStorage.compact(data.storage());
    }

    public static <T> PalettedContainer<T> copy(IndexedIterable<T> ids, PalettedContainer.PaletteProvider provider,
            PalettedContainer.Data<T> data) {
        var palette = data.palette();
        List<T> entries;
        // The global palette uses registry IDs directly; its factory ignores local entries.
        if (palette instanceof IdListPalette<?>) entries = List.of();
        else {
            entries = new ArrayList<>(palette.getSize());
            for (int i = 0; i < palette.getSize(); i++) entries.add(palette.get(i));
        }
        // This constructor creates the palette with the new container as listener.
        // PalettedContainer.copy() instead retains the old Array/SingularPalette listener.
        var compact = compactIndices(ids, provider, data);
        // Encoding already made an independent copy. Dense and custom sources still need their native copy.
        var storage = compact == data.storage() ? data.storage().copy() : compact;
        return new PalettedContainer<>(ids, provider, data.configuration(), storage, entries);
    }
}
