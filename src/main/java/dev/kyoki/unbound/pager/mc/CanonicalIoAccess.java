package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import java.util.concurrent.CompletableFuture;
import net.minecraft.util.math.ChunkPos;

/** Admission observes prior writes on the existing native IO lane. */
public interface CanonicalIoAccess {
    CompletableFuture<CanonicalBeacon.Body> unbound$beaconBody(FrameState frame, ChunkPos pos,
            dev.kyoki.unbound.spatial.ExactInteger sectionY, CanonicalBeacon.Lease previous);
    CompletableFuture<CanonicalBeacon.Read> unbound$beaconStep(FrameState frame, ChunkPos pos, int localX, int localZ,
            int topSection, dev.kyoki.unbound.spatial.ExactInteger cursor, CanonicalBeacon.Lease previous);
    CompletableFuture<UnboundStorage.WindowRead> unbound$inspectCaptured(FrameState frame, ChunkPos pos);
    CompletableFuture<CanonicalIo.Snapshot> unbound$snapshotCaptured(FrameState frame, ChunkPos pos);
    CompletableFuture<Boolean> unbound$publishCaptured(CanonicalIo.Snapshot snapshot, FrameState frame, ChunkPos pos, net.minecraft.nbt.NbtCompound completed);
    CompletableFuture<Void> unbound$releaseSnapshot(CanonicalIo.Snapshot snapshot);
    CompletableFuture<CanonicalIo.SavedLightRead> unbound$leaseSavedLight(CanonicalIo.Snapshot snapshot, FrameState frame, ChunkPos pos);
    CompletableFuture<net.minecraft.nbt.NbtCompound> unbound$captureSkyWitnesses(FrameState frame, ChunkPos pos);
    CompletableFuture<Boolean> unbound$validateSkyWitnesses(FrameState frame, ChunkPos pos, net.minecraft.nbt.NbtCompound witnesses);
}
