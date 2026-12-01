package dev.kyoki.unbound.worldgen;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.world.chunk.PalettedContainer;

/**
 * Access to native packed palettes. Sources must be worker-confined or immutable published data.
 * Copies have resize listeners belonging to the new container.
 */
public interface GenerationPaletteAccess<T> {
    PalettedContainer<T> unbound$independentCopy();
    boolean unbound$countLocal(PalettedContainer.Counter<T> counter);
    NbtCompound unbound$encodeStagePalette();
}
