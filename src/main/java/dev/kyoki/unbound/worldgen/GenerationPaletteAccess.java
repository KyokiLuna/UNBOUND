package dev.kyoki.unbound.worldgen;

import net.minecraft.world.chunk.PalettedContainer;

/** Native packed palette copy with a resize listener belonging to the new container. */
public interface GenerationPaletteAccess<T> {
    PalettedContainer<T> unbound$independentCopy();
}
