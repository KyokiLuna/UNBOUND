package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationPaletteAccess;
import dev.kyoki.unbound.worldgen.BlockLightCandidates;
import dev.kyoki.unbound.worldgen.GenerationPaletteCopies;
import dev.kyoki.unbound.worldgen.LocalPaletteCounts;
import dev.kyoki.unbound.worldgen.NativePaletteEncoding;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Copies a worker-confined or immutable published palette; mutable sources must not have concurrent writers. */
@Mixin(PalettedContainer.class)
public abstract class GenerationPaletteMixin<T> implements GenerationPaletteAccess<T> {
    @Shadow @Final private IndexedIterable<T> idList;
    @Shadow @Final private PalettedContainer.PaletteProvider paletteProvider;
    @Shadow private volatile PalettedContainer.Data<T> data;
    @Shadow public abstract void lock();
    @Shadow public abstract void unlock();

    @Inject(method = "serialize", at = @At("HEAD"), cancellable = true)
    private void unbound$encodeUniformPalette(IndexedIterable<T> ids, PalettedContainer.PaletteProvider provider,
            CallbackInfoReturnable<ReadableContainer.Serialized<T>> result) {
        if (!PalettedContainer.class.equals(getClass()) || provider != paletteProvider || !NativePaletteEncoding.supports(provider, data)) return;
        lock();
        try {
            var captured = data;
            if (NativePaletteEncoding.supports(provider, captured)) result.setReturnValue(NativePaletteEncoding.encodeUniform(captured));
        } finally { unlock(); }
    }

    @Override public PalettedContainer<T> unbound$independentCopy() {
        // LockHelper detects concurrent access rather than coordinating readers. Immutable stage
        // snapshots legitimately have several readers; each copies the same safely published data.
        PalettedContainer.Data<T> captured = data;
        return GenerationPaletteCopies.copy(idList, paletteProvider, captured);
    }
    @Override public boolean unbound$countLocal(PalettedContainer.Counter<T> counter) {
        return LocalPaletteCounts.count(data, counter);
    }
    @Override public boolean unbound$matchingRows(java.util.function.Predicate<T> predicate, long[] rows) {
        if (paletteProvider != PalettedContainer.PaletteProvider.BLOCK_STATE) return false;
        var captured = data;
        int size = captured.palette().getSize();
        return BlockLightCandidates.matchingRows(captured, predicate, rows)
                && data == captured && captured.palette().getSize() == size;
    }
}
