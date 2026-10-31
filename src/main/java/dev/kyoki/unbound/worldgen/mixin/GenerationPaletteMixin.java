package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationPaletteAccess;
import dev.kyoki.unbound.worldgen.GenerationPaletteCopies;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes a confined native snapshot; palette copying stays in ordinary code. */
@Mixin(PalettedContainer.class)
public abstract class GenerationPaletteMixin<T> implements GenerationPaletteAccess<T> {
    @Shadow @Final private IndexedIterable<T> idList;
    @Shadow @Final private PalettedContainer.PaletteProvider paletteProvider;
    @Shadow private volatile PalettedContainer.Data<T> data;
    @Shadow public abstract void lock();
    @Shadow public abstract void unlock();

    @Override public PalettedContainer<T> unbound$independentCopy() {
        lock();
        try { return GenerationPaletteCopies.copy(idList, paletteProvider, data); }
        finally { unlock(); }
    }
}
