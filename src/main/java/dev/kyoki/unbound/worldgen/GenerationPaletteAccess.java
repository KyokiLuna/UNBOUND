package dev.kyoki.unbound.worldgen;

import net.minecraft.world.chunk.PalettedContainer;

/**
 * Native packed palette copy with a resize listener belonging to the new container.
 * Sources must be worker-confined or immutable published data; immutable readers may copy concurrently.
 */
public interface GenerationPaletteAccess<T> {
    /** Only for unpublished sections whose packed storage is exclusively owned by this builder. */
    void unbound$compactOwned();
    /** Caller holds the container lock. Null unless the native storage proves one value. */
    T unbound$singularValue(PalettedContainer.PaletteProvider provider);
    PalettedContainer<T> unbound$independentCopy();
    boolean unbound$countLocal(PalettedContainer.Counter<T> counter);
    /** Take a one-pass read of the current local palette. A false return requires ordinary section reads. */
    boolean unbound$matchingRows(java.util.function.Predicate<T> predicate, long[] rows);
}
