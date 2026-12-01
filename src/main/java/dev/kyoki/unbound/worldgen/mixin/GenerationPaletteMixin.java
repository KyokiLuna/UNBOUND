package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationPaletteAccess;
import dev.kyoki.unbound.worldgen.GenerationPaletteCopies;
import dev.kyoki.unbound.worldgen.GenerationStagePalette;
import dev.kyoki.unbound.worldgen.LocalPaletteCounts;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Copies a worker-confined or immutable published palette; mutable sources must not have concurrent writers. */
@Mixin(PalettedContainer.class)
public abstract class GenerationPaletteMixin<T> implements GenerationPaletteAccess<T> {
    @Shadow @Final private IndexedIterable<T> idList;
    @Shadow @Final private PalettedContainer.PaletteProvider paletteProvider;
    @Shadow private volatile PalettedContainer.Data<T> data;
    @Override public PalettedContainer<T> unbound$independentCopy() {
        // LockHelper detects concurrent access rather than coordinating readers. Immutable stage
        // snapshots legitimately have several readers; each copies the same safely published data.
        PalettedContainer.Data<T> captured = data;
        return GenerationPaletteCopies.copy(idList, paletteProvider, captured);
    }
    @Override public boolean unbound$countLocal(PalettedContainer.Counter<T> counter) {
        return LocalPaletteCounts.count(data, counter);
    }
    @Override public NbtCompound unbound$encodeStagePalette() {
        return GenerationStagePalette.encode(idList, data);
    }
}
