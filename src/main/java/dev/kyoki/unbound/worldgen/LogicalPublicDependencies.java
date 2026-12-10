package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Either;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Projected public recipients obtain their real dependencies from the unchanged private source DAG. */
public final class LogicalPublicDependencies {
    private LogicalPublicDependencies() { }

    /** Hold the exact native attempt's source result closure until its own generation future settles. */
    public static <T> CompletableFuture<T> produce(ServerWorld world, ChunkGenerator generator,
            ChunkHolder holder, ChunkStatus status, Supplier<CompletableFuture<T>> nativeUpgrade) {
        if (!(generator instanceof LogicalChunkGenerator logical)
                || !status.isAtLeast(ChunkStatus.STRUCTURE_REFERENCES) || status.isAtLeast(ChunkStatus.FULL))
            return nativeUpgrade.get();
        GenerationContext context = logical.capture();
        if (!logical.projectedWindow(context, world)) return nativeUpgrade.get();
        var pin = logical.sourceRepository(context).demand().open(holder.getPos().toLong());
        try {
            var future = nativeUpgrade.get();
            future.whenComplete((result, failure) -> pin.close());
            return future;
        } catch (RuntimeException | Error failure) {
            pin.close();
            throw failure;
        }
    }

    static boolean eligible(ChunkStatus status) {
        return status == ChunkStatus.STRUCTURE_REFERENCES || status == ChunkStatus.BIOMES
                || status == ChunkStatus.NOISE || status == ChunkStatus.SURFACE
                || status == ChunkStatus.CARVERS || status == ChunkStatus.FEATURES;
    }

    public static CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> region(ServerWorld world,
            ChunkGenerator generator, ThreadedAnvilChunkStorage storage, ChunkHolder holder, ChunkStatus status,
            Supplier<CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>>> nativeRegion, Executor priority) {
        if (!eligible(status) || !(generator instanceof LogicalChunkGenerator logical)) return nativeRegion.get();
        GenerationContext context = logical.capture();
        if (!logical.projectedWindow(context, world)) return nativeRegion.get();
        // The previous native future may still be loading. Its actual chunk must authorize the
        // fresh fast path; an absent snapshot is neither fresh terrain nor a reason to load a halo.
        return afterCenter(holder.getChunkAt(status.getPrevious(), storage),
                chunk -> logical.projectedBiomes(context, chunk), nativeRegion, priority);
    }

    static CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> afterCenter(
            CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> previous, Predicate<Chunk> projected,
            Supplier<CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>>> nativeRegion, Executor priority) {
        return previous.thenComposeAsync(result -> result.map(chunk -> projected.test(chunk)
                        ? CompletableFuture.completedFuture(Either.<List<Chunk>, ChunkHolder.Unloaded>left(List.of(chunk)))
                        : nativeRegion.get(),
                unloaded -> CompletableFuture.completedFuture(Either.<List<Chunk>, ChunkHolder.Unloaded>right(unloaded))), priority);
    }
}
