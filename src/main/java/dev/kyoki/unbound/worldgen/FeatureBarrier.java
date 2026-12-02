package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Util;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

/** Completes private owner contributions before the recipient's native light initialization. */
public final class FeatureBarrier {
    private static final ThreadLocal<Boolean> NATIVE_TASK = ThreadLocal.withInitial(() -> false);
    private FeatureBarrier() { }

    public static boolean intercept(ChunkStatus status) { return status == ChunkStatus.INITIALIZE_LIGHT && !NATIVE_TASK.get(); }

    public static boolean interceptFeatures(ChunkStatus status) { return status == ChunkStatus.FEATURES && !NATIVE_TASK.get(); }

    public static boolean interceptReferences(ChunkStatus status) { return status == ChunkStatus.STRUCTURE_REFERENCES && !NATIVE_TASK.get(); }

    public static <T> T nativeTask(Supplier<T> action) {
        boolean previous = NATIVE_TASK.get();
        NATIVE_TASK.set(true);
        try { return action.get(); }
        finally { NATIVE_TASK.set(previous); }
    }

    public static <T> CompletableFuture<T> generateFeatures(GenerationContext context,
            Supplier<CompletableFuture<T>> nativeTask) {
        return generateCaptured(context, Util.getMainWorkerExecutor(), nativeTask);
    }

    static <T> CompletableFuture<T> generateCaptured(GenerationContext context, Executor nativeWorkers,
            Supplier<CompletableFuture<T>> nativeTask) {
        // Return the priority actor promptly instead of running private noise inside its serial task.
        // Only this root is queued; its single-flight dependencies descend inline on the native worker.
        return CompletableFuture.supplyAsync(() -> context.call(() -> nativeTask(nativeTask)), nativeWorkers)
                .thenCompose(result -> result);
    }

    public static CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> initialize(Executor executor, ServerWorld world,
            LogicalChunkGenerator generator, List<Chunk> original,
            Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> nativeTask) {
        GenerationContext context = generator.context();
        Chunk center = original.get(original.size() / 2);
        if (!center.getStatus().isAtLeast(ChunkStatus.FEATURES))
            throw new IllegalStateException("Logical light initialization requires its completed feature recipient");
        // Admit the independent recipient on the native worker pool, rather than merge inside the
        // serial chunk-priority actor. Private dependencies descend inline and never consume live
        // neighboring FEATURES recipients; POI publication queues native server-thread callbacks.
        // Requesting another public 3x3 here expanded vanilla's 3x3 feature halo to 5x5 for every FULL.
        Executor workers = Util.getMainWorkerExecutor();
        return generateCaptured(context, workers, () -> {
            var terrain = VerticalTerrainGeneration.prepare(context, center, world.getServer());
            generator.finishFeatureProjection(context, center);
            return initializeAfterTerrain(context, workers, terrain, points -> generator.finishFeatureTerrain(context, center, points), nativeTask);
        });
    }

    static <T> CompletableFuture<T> initializeAfterTerrain(GenerationContext context, Executor workers,
            CompletableFuture<VerticalTerrain.Sample[]> terrain, Consumer<VerticalTerrain.Sample[]> apply,
            Supplier<CompletableFuture<T>> nativeTask) {
        Function<VerticalTerrain.Sample[], CompletableFuture<T>> ready = points ->
                initializeCaptured(context, () -> apply.accept(points), nativeTask);
        // Merge and GPU sampling are independent. A pending GPU command leaves this native worker free.
        return terrain.isDone() ? terrain.thenCompose(ready) : terrain.thenComposeAsync(ready, workers);
    }

    static <T> CompletableFuture<T> initializeCaptured(GenerationContext context, Runnable merge,
            Supplier<CompletableFuture<T>> nativeTask) {
        return context.call(() -> {
            merge.run();
            return nativeTask(nativeTask);
        });
    }
}
