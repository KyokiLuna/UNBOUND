package dev.kyoki.unbound.worldgen;

import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.world.chunk.ArrayPalette;
import net.minecraft.world.chunk.BiMapPalette;
import net.minecraft.world.chunk.PalettedContainer;

/** Native local palette IDs index a small count array directly. */
public final class LocalPaletteCounts {
    private LocalPaletteCounts() { }

    /** Only for the native section counter, whose three sums are independent of iteration order. */
    public static <T> boolean count(PalettedContainer.Data<T> data, PalettedContainer.Counter<T> counter) {
        var palette = data.palette();
        var packed = data.storage();
        if ((packed.getClass() != PackedIntegerArray.class && !(packed instanceof SectionWordStorage))
                || (palette.getClass() != ArrayPalette.class && palette.getClass() != BiMapPalette.class)
                || palette.getSize() <= 1 || packed.getElementBits() > 8) return false;
        // Include the complete native index range. For an invalid stored ID the palette
        // still reports its native missing-entry failure when its count is consumed.
        var counts = new int[1 << packed.getElementBits()];
        packed.forEach(id -> counts[id]++);
        for (int id = 0; id < counts.length; id++) {
            if (counts[id] != 0) counter.accept(palette.get(id), counts[id]);
        }
        return true;
    }
}
