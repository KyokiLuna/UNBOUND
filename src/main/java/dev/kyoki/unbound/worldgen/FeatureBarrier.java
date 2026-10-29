package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Either;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

/** Acquires real temporary FEATURES tickets before merging isolated owner writes and initializing light. */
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
        List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> owners = new ArrayList<>(9);
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++)
            owners.add(world.getChunkManager().getChunkFutureSyncOnMainThread(center.getPos().x + x, center.getPos().z + z, ChunkStatus.FEATURES, true));
        return CompletableFuture.allOf(owners.toArray(CompletableFuture[]::new)).thenComposeAsync(ignored -> {
            List<Chunk> neighbors = new ArrayList<>(9);
            for (var future : owners) {
                Either<Chunk, ChunkHolder.Unloaded> result = future.join();
                if (result.right().isPresent()) return CompletableFuture.completedFuture(Either.right(result.right().orElseThrow()));
                neighbors.add(result.left().orElseThrow());
            }
            requireNeighborhood(center, neighbors);
            generator.finalizeFeatures(center, neighbors);
            return nativeTask(nativeTask);
        }, context.executor(executor));
    }

    private static void requireNeighborhood(Chunk center, List<Chunk> neighbors) {
        if (neighbors.size() != 9) throw new IllegalStateException("Logical INITIALIZE_LIGHT requires nine completed feature owners");
        for (int i = 0; i < neighbors.size(); i++) {
            Chunk chunk = neighbors.get(i);
            if (!chunk.getStatus().isAtLeast(ChunkStatus.FEATURES)) throw new IllegalStateException("Feature owner has not completed: " + chunk.getPos());
            if (chunk.getPos().x != center.getPos().x + i % 3 - 1 || chunk.getPos().z != center.getPos().z + i / 3 - 1)
                throw new IllegalStateException("Logical INITIALIZE_LIGHT neighborhood is not an ordered three-by-three region");
        }
    }
}
