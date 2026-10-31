package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Either;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

/** Completes private owner contributions before the recipient's native light initialization. */
public final class FeatureBarrier {
    private static final ThreadLocal<Boolean> NATIVE_TASK = ThreadLocal.withInitial(() -> false);
    private FeatureBarrier() { }

    public static boolean intercept(ChunkStatus status) { return status == ChunkStatus.INITIALIZE_LIGHT && !NATIVE_TASK.get(); }

    public static <T> T nativeTask(Supplier<T> action) {
        boolean previous = NATIVE_TASK.get();
        NATIVE_TASK.set(true);
        try { return action.get(); }
        finally { NATIVE_TASK.set(previous); }
    }

    public static CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> initialize(Executor executor, ServerWorld world,
            LogicalChunkGenerator generator, List<Chunk> original,
            Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> nativeTask) {
        GenerationContext context = generator.context();
        Chunk center = original.get(original.size() / 2);
        if (!center.getStatus().isAtLeast(ChunkStatus.FEATURES))
            throw new IllegalStateException("Logical light initialization requires its completed feature recipient");
        // Already on vanilla's generation worker. FeatureIsolation resolves immutable private recipes
        // through its descending stage DAG; it never consumes neighboring live FEATURES recipients.
        // Requesting another public 3x3 here expanded vanilla's 3x3 feature halo to 5x5 for every FULL.
        return initializeCaptured(context, () -> generator.finalizeFeatures(center), nativeTask);
    }

    static <T> CompletableFuture<T> initializeCaptured(GenerationContext context, Runnable merge,
            Supplier<CompletableFuture<T>> nativeTask) {
        return context.call(() -> {
            merge.run();
            return nativeTask(nativeTask);
        });
    }
}
