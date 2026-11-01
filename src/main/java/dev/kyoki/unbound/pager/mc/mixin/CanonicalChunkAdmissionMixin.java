package dev.kyoki.unbound.pager.mc.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CanonicalChunkAdmission;
import dev.kyoki.unbound.pager.mc.RegionStorageAccess;
import dev.kyoki.unbound.pager.mc.CanonicalIoAccess;
import dev.kyoki.unbound.pager.mc.CanonicalSavedLight;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.thread.ThreadExecutor;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.poi.PointOfInterestStorage;
import net.minecraft.world.storage.VersionedChunkStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Intercept before loadChunk attaches its generic exception-to-new-ProtoChunk recovery. */
@Mixin(ThreadedAnvilChunkStorage.class)
public abstract class CanonicalChunkAdmissionMixin {
    @Shadow private ServerWorld world;
    @Shadow private PointOfInterestStorage pointOfInterestStorage;
    @Shadow private ThreadExecutor<Runnable> mainThreadExecutor;
    @Shadow private Chunk getProtoChunk(ChunkPos pos) { throw new AssertionError(); }
    @Shadow private byte mark(ChunkPos pos, ChunkStatus.ChunkType type) { throw new AssertionError(); }

    @Inject(method = "loadChunk", at = @At("HEAD"), cancellable = true)
    private void unbound$admitReadyPages(ChunkPos pos, CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> cir) {
        var worker = ((VersionedChunkStorage)(Object)this).worker;
        var storage = ((RegionStorageAccess)(Object)worker.storage).unbound$storage();
        if (storage == null || !storage.canonicalSections()) return;
        var live = RebaseEngine.of(world.getServer()).frameOf(world);
        var captured = live.state();
        var io = (CanonicalIoAccess)(Object)worker;
        var inspected = io.unbound$snapshotCaptured(captured, pos);
        cir.setReturnValue(CanonicalChunkAdmission.load(world, storage, captured, pos, io, inspected).thenApplyAsync(result -> {
            try {
                if (!live.state().equals(captured)) throw new IllegalStateException("Destination frame changed before canonical chunk admission");
                if (result.isEmpty()) return Either.left(getProtoChunk(pos));
                var loaded = result.orElseThrow();
                Chunk chunk = ChunkSerializer.deserialize(world, pointOfInterestStorage, pos, loaded.nbt());
                CanonicalSavedLight.attach(world, chunk, loaded.savedLight());
                mark(pos, chunk.getStatus().getChunkType());
                return Either.left(chunk);
            } catch (RuntimeException | Error failure) {
                result.ifPresent(loaded -> { if (loaded.savedLight() != null) loaded.savedLight().close(); });
                throw failure;
            }
        }, mainThreadExecutor));
    }
}
