package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kyoki.unbound.worldgen.GenerationPaletteAccess;
import dev.kyoki.unbound.worldgen.BlockLightCandidates;
import dev.kyoki.unbound.worldgen.GenerationPaletteCopies;
import dev.kyoki.unbound.worldgen.LocalPaletteCounts;
import dev.kyoki.unbound.worldgen.NativePaletteEncoding;
import dev.kyoki.unbound.worldgen.PaletteGuard;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.util.thread.LockHelper;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.SingularPalette;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Redirect;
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

    @Unique @PaletteGuard.Slot private volatile LockHelper unbound$guardState;
    @Unique private static final VarHandle unbound$guardAccess = PaletteGuard.access(MethodHandles.lookup());

    // The private vanilla field is read only at the two call sites below.
    // Leave custom subclasses and their native helpers alone.
    // Loom resolves a wildcard to just one overload in the intermediary refmap.
    @Redirect(method = {
            "<init>(Lnet/minecraft/util/collection/IndexedIterable;Lnet/minecraft/world/chunk/PalettedContainer$PaletteProvider;Lnet/minecraft/world/chunk/PalettedContainer$DataProvider;Lnet/minecraft/util/collection/PaletteStorage;Ljava/util/List;)V",
            "<init>(Lnet/minecraft/util/collection/IndexedIterable;Lnet/minecraft/world/chunk/PalettedContainer$PaletteProvider;Lnet/minecraft/world/chunk/PalettedContainer$Data;)V",
            "<init>(Lnet/minecraft/util/collection/IndexedIterable;Ljava/lang/Object;Lnet/minecraft/world/chunk/PalettedContainer$PaletteProvider;)V"
    }, at = @At(value = "NEW", target = "net/minecraft/util/thread/LockHelper"), require = 3)
    private LockHelper unbound$paletteGuard(String name) {
        if (!PalettedContainer.class.equals(getClass()) || !"PalettedContainer".equals(name)) return new LockHelper(name);
        return PaletteGuard.placeholder();
    }

    @Redirect(method = "lock", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/thread/LockHelper;lock()V"))
    private void unbound$acquirePalette(LockHelper nativeGuard) {
        if (nativeGuard != PaletteGuard.placeholder()) nativeGuard.lock();
        else PaletteGuard.lock(unbound$guardAccess, this);
    }

    @Redirect(method = "unlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/thread/LockHelper;unlock()V"))
    private void unbound$releasePalette(LockHelper nativeGuard) {
        if (nativeGuard != PaletteGuard.placeholder()) nativeGuard.unlock();
        else PaletteGuard.unlock(unbound$guardAccess, this);
    }

    @Inject(method = "serialize", at = @At("HEAD"), cancellable = true)
    private void unbound$encodeNativePalette(IndexedIterable<T> ids, PalettedContainer.PaletteProvider provider,
            CallbackInfoReturnable<ReadableContainer.Serialized<T>> result) {
        if (!PalettedContainer.class.equals(getClass()) || provider != paletteProvider || !NativePaletteEncoding.supports(provider, data)) return;
        lock();
        try {
            var captured = data;
            if (NativePaletteEncoding.supports(provider, captured)) result.setReturnValue(NativePaletteEncoding.encode(provider, captured));
        } finally { unlock(); }
    }

    @ModifyExpressionValue(method = "read", at = @At(value = "NEW", target = "net/minecraft/world/chunk/PalettedContainer"), require = 1)
    private static PalettedContainer<?> unbound$compactDecoded(PalettedContainer<?> decoded) {
        ((GenerationPaletteAccess<?>)decoded).unbound$compactOwned();
        return decoded;
    }

    @Override public T unbound$singularValue(PalettedContainer.PaletteProvider provider) {
        var captured = data;
        return paletteProvider == provider && captured.palette().getClass() == SingularPalette.class
                && NativePaletteEncoding.supports(provider, captured) ? captured.palette().get(0) : null;
    }

    @Override public void unbound$compactOwned() {
        if (!getClass().equals(PalettedContainer.class)) return;
        var captured = data;
        var storage = GenerationPaletteCopies.compactIndices(idList, paletteProvider, captured);
        if (storage != captured.storage())
            data = new PalettedContainer.Data<>(captured.configuration(), storage, captured.palette());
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
