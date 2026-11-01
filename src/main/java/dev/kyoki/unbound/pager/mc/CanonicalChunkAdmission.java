package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.simulation.CanonicalPageSimulation;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Util;
import net.minecraft.util.math.ChunkPos;

/** Native load waits on real preparation; failures never enter vanilla's regenerate-on-IO-error handler. */
public final class CanonicalChunkAdmission {
    private CanonicalChunkAdmission() { }
    public record Loaded(NbtCompound nbt, CanonicalSavedLight.Lease savedLight) { }
    public static CompletableFuture<Optional<Loaded>> load(ServerWorld world, UnboundStorage storage, FrameState frame,
            ChunkPos pos, CanonicalIoAccess io, CompletableFuture<CanonicalIo.Snapshot> inspected) {
        return inspected.thenCompose(snapshot -> {
            var state = snapshot.read();
            try {
                if (!state.anyStored() && state.nbt() == null)
                    return io.unbound$releaseSnapshot(snapshot).thenApply(unused -> Optional.<Loaded>empty());
                if (state.ready()) return io.unbound$leaseSavedLight(snapshot, frame, pos)
                        .thenCompose(read -> read.stale()
                                ? load(world, storage, frame, pos, io, io.unbound$snapshotCaptured(frame, pos))
                                : CompletableFuture.completedFuture(Optional.of(new Loaded(state.nbt(), read.lease()))));
                if (state.nbt() != null && state.missingSections().isEmpty() && !state.needsLighting()) {
                    CanonicalPageSimulation.prepare(state.nbt(), state.pageMetadata(), state.needsPendingPreparation());
                    return io.unbound$releaseSnapshot(snapshot).thenApply(unused -> Optional.of(new Loaded(state.nbt(), null)));
                }
                return CompletableFuture.supplyAsync(() -> {
                    try { return CanonicalChunkPreparation.prepare(world, storage, frame, pos); }
                    catch (IOException failure) { throw new UncheckedIOException("Canonical destination remains unadmitted at " + pos, failure); }
                }, Util.getMainWorkerExecutor()).thenCompose(prepared ->
                        io.unbound$publishCaptured(snapshot, frame, pos, prepared).thenCompose(published -> published
                                ? CompletableFuture.completedFuture(Optional.of(new Loaded(prepared, null)))
                                : load(world, storage, frame, pos, io, io.unbound$snapshotCaptured(frame, pos))))
                        .exceptionallyCompose(failure -> io.unbound$releaseSnapshot(snapshot)
                                .thenCompose(unused -> CompletableFuture.failedFuture(failure)));
            } catch (Exception failure) {
                return io.unbound$releaseSnapshot(snapshot).thenCompose(unused -> CompletableFuture.failedFuture(failure));
            }
        });
    }
}
