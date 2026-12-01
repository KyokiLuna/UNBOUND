package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.SingularPalette;

/** Encodes a native constant section without allocating a voxel index array. */
public final class NativePaletteEncoding {
    private NativePaletteEncoding() { }

    public static boolean supports(PalettedContainer.PaletteProvider provider, PalettedContainer.Data<?> data) {
        return (provider == PalettedContainer.PaletteProvider.BLOCK_STATE || provider == PalettedContainer.PaletteProvider.BIOME)
                && data.palette().getClass() == SingularPalette.class
                && data.storage().getClass() == EmptyPaletteStorage.class
                && data.storage().getSize() == provider.getContainerSize();
    }

    /** The native caller owns the container guard. Both native providers encode one entry with zero storage bits. */
    public static <T> ReadableContainer.Serialized<T> encodeUniform(PalettedContainer.Data<T> data) {
        var entries = new ArrayList<T>(1);
        entries.add(data.palette().get(0));
        return new ReadableContainer.Serialized<>(entries, Optional.empty());
    }
}
