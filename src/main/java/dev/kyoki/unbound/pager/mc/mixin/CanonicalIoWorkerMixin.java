package dev.kyoki.unbound.pager.mc.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.mc.CanonicalIo;
import dev.kyoki.unbound.pager.mc.CanonicalIoAccess;
import dev.kyoki.unbound.pager.mc.RegionStorageAccess;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.scanner.NbtScanner;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.RegionBasedStorage;
import net.minecraft.world.storage.StorageIoWorker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Canonical requests use native serial IO, with no physical-key coalescing between different frames. */
@Mixin(StorageIoWorker.class)
public abstract class CanonicalIoWorkerMixin implements CanonicalIoAccess {
    @Shadow @Final private RegionBasedStorage storage;
    @Shadow @Final private AtomicBoolean closed;
    @Shadow private <T> CompletableFuture<T> run(Supplier<Either<T, Exception>> task) { throw new AssertionError(); }
    @Shadow private void writeRemainingResults() { throw new AssertionError(); }
    @Unique private CanonicalIo unbound$captured;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void unbound$owner(Path directory, boolean sync, String name, CallbackInfo ci) {
        var owner = ((RegionStorageAccess)(Object)storage).unbound$storage();
        if (owner != null && owner.canonicalSections()) unbound$captured = new CanonicalIo(owner);
    }
    @Unique private <T> CompletableFuture<T> unbound$run(Callable<T> action) {
        return run(() -> {
            try { return Either.left(action.call()); }
            catch (Exception failure) { return Either.right(failure); }
        });
    }

    @Inject(method = "setResult", at = @At("HEAD"), cancellable = true)
    private void unbound$writeSource(ChunkPos pos, NbtCompound nbt, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (unbound$captured == null) return;
        FrameState source = unbound$captured.capture();
        cir.setReturnValue(unbound$captured.enqueueWrite(source, pos, nbt, this::unbound$run));
    }
    @Inject(method = "writeResult", at = @At("HEAD"), cancellable = true)
    private void unbound$publishBackgroundColumn(CallbackInfo ci) {
        if (unbound$captured == null) return;
        // Vanilla schedules this callback at BACKGROUND priority after foreground admission.
        // Keep its one-result granularity while replacing the physical-key Result map.
        if (unbound$captured.writeNext()) writeRemainingResults();
        ci.cancel();
    }
    @Inject(method = "readChunkData", at = @At("HEAD"), cancellable = true)
    private void unbound$readSource(ChunkPos pos, CallbackInfoReturnable<CompletableFuture<Optional<NbtCompound>>> cir) {
        if (unbound$captured == null) return;
        unbound$captured.fence();
        FrameState source = unbound$captured.capture();
        cir.setReturnValue(unbound$run(() -> Optional.ofNullable(unbound$captured.read(source, pos))));
    }
    @Inject(method = "scanChunk", at = @At("HEAD"), cancellable = true)
    private void unbound$scanSource(ChunkPos pos, NbtScanner scanner, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (unbound$captured == null) return;
        unbound$captured.fence();
        FrameState source = unbound$captured.capture();
        cir.setReturnValue(unbound$run(() -> { unbound$captured.scan(source, pos, scanner); return null; }));
    }
    @Override public CompletableFuture<dev.kyoki.unbound.pager.mc.CanonicalBeacon.Body> unbound$beaconBody(
            FrameState frame, ChunkPos pos, dev.kyoki.unbound.spatial.ExactInteger sectionY,
            dev.kyoki.unbound.pager.mc.CanonicalBeacon.Lease previous) {
        if (unbound$captured == null) return CompletableFuture.failedFuture(new IllegalStateException("This IO owner is not canonical"));
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.beaconBody(frame, pos, sectionY, previous,
                lease -> unbound$run(() -> { unbound$captured.release(lease); return null; })));
    }
    @Override public CompletableFuture<dev.kyoki.unbound.pager.mc.CanonicalBeacon.Read> unbound$beaconStep(
            FrameState frame, ChunkPos pos, int localX, int localZ, int topSection,
            dev.kyoki.unbound.spatial.ExactInteger cursor, dev.kyoki.unbound.pager.mc.CanonicalBeacon.Lease previous) {
        if (unbound$captured == null) return CompletableFuture.failedFuture(new IllegalStateException("This IO owner is not canonical"));
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.beaconStep(frame, pos, localX, localZ, topSection, cursor, previous,
                lease -> unbound$run(() -> { unbound$captured.release(lease); return null; })));
    }
    @Override public CompletableFuture<UnboundStorage.WindowRead> unbound$inspectCaptured(FrameState frame, ChunkPos pos) {
        if (unbound$captured == null) return CompletableFuture.failedFuture(new IllegalStateException("This IO owner is not canonical"));
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.inspect(frame, pos));
    }
    @Override public CompletableFuture<CanonicalIo.Snapshot> unbound$snapshotCaptured(FrameState frame, ChunkPos pos) {
        if (unbound$captured == null) return CompletableFuture.failedFuture(new IllegalStateException("This IO owner is not canonical"));
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.snapshot(frame, pos));
    }
    @Override public CompletableFuture<Boolean> unbound$publishCaptured(CanonicalIo.Snapshot snapshot, FrameState frame, ChunkPos pos, NbtCompound completed) {
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.publish(snapshot, frame, pos, completed));
    }
    @Override public CompletableFuture<Void> unbound$releaseSnapshot(CanonicalIo.Snapshot snapshot) {
        return unbound$run(() -> { unbound$captured.release(snapshot); return null; });
    }
    @Override public CompletableFuture<CanonicalIo.SavedLightRead> unbound$leaseSavedLight(CanonicalIo.Snapshot snapshot, FrameState frame, ChunkPos pos) {
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.savedLight(snapshot, frame, pos,
                lease -> unbound$run(() -> { unbound$captured.release(lease); return null; })));
    }
    @Override public CompletableFuture<NbtCompound> unbound$captureSkyWitnesses(FrameState frame, ChunkPos pos) {
        if (unbound$captured == null) return CompletableFuture.failedFuture(new IllegalStateException("This IO owner is not canonical"));
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.captureSkyWitnesses(frame, pos));
    }
    @Override public CompletableFuture<Boolean> unbound$validateSkyWitnesses(FrameState frame, ChunkPos pos, NbtCompound witnesses) {
        if (unbound$captured == null) return CompletableFuture.failedFuture(new IllegalStateException("This IO owner is not canonical"));
        NbtCompound captured = witnesses.copy();
        unbound$captured.fence();
        return unbound$run(() -> unbound$captured.validateSkyWitnesses(frame, pos, captured));
    }
    @Inject(method = "completeAll", at = @At("HEAD"), cancellable = true)
    private void unbound$barrier(boolean sync, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (unbound$captured != null) {
            unbound$captured.fence();
            cir.setReturnValue(unbound$run(() -> unbound$captured.pendingCompletion())
                    .thenCompose(pending -> pending.handle((unused, failure) -> null))
                    // An older failed write may have a successful replacement before this
                    // barrier. The actor's current unsaved-write set decides flush success.
                    .thenCompose(unused -> unbound$run(() -> { unbound$captured.complete(sync); return null; })));
        }
    }
    @Inject(method = "close", at = @At("HEAD"))
    private void unbound$finishBeforeShutdown(CallbackInfo ci) throws IOException {
        if (unbound$captured == null || closed.get()) return;
        try { ((StorageIoWorker)(Object)this).completeAll(true).join(); }
        catch (java.util.concurrent.CompletionException failure) { throw new IOException("Canonical IO cannot close with unsaved writes", failure.getCause()); }
    }
}
