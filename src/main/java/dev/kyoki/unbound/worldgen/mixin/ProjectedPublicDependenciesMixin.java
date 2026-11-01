package dev.kyoki.unbound.worldgen.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.worldgen.LogicalPublicDependencies;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ChunkTaskPrioritySystem;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.thread.MessageListener;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ThreadedAnvilChunkStorage.class)
public abstract class ProjectedPublicDependenciesMixin {
    @Shadow @Final private ServerWorld world;
    @Shadow private ChunkGenerator chunkGenerator;
    @Shadow @Final private MessageListener<ChunkTaskPrioritySystem.Task<Runnable>> worldGenExecutor;
    @Shadow private CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> getRegion(
            ChunkHolder holder, int margin, IntFunction<ChunkStatus> distanceToStatus) { throw new AssertionError(); }

    @Redirect(method = "upgradeChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ThreadedAnvilChunkStorage;getRegion(Lnet/minecraft/server/world/ChunkHolder;ILjava/util/function/IntFunction;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> unbound$recipientRegion(
            ThreadedAnvilChunkStorage storage, ChunkHolder center, int margin, IntFunction<ChunkStatus> statuses,
            ChunkHolder requested, ChunkStatus status) {
        return LogicalPublicDependencies.region(world, chunkGenerator, storage, center, status,
                () -> getRegion(center, margin, statuses),
                task -> worldGenExecutor.send(ChunkTaskPrioritySystem.createMessage(requested, task)));
    }
}
