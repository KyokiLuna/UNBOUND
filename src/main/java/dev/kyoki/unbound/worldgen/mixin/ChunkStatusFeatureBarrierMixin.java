package dev.kyoki.unbound.worldgen.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.worldgen.FeatureBarrier;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureTemplateManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkStatus.class)
public abstract class ChunkStatusFeatureBarrierMixin {
    @Inject(method = "runGenerationTask", at = @At("HEAD"), cancellable = true)
    private void unbound$mergeBeforeLight(Executor executor, ServerWorld world, ChunkGenerator generator, StructureTemplateManager templates,
            ServerLightingProvider lighting, Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter,
            List<Chunk> original, CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> cir) {
        ChunkStatus status = (ChunkStatus)(Object)this;
        if (FeatureBarrier.intercept(status) && generator instanceof LogicalChunkGenerator logical)
            cir.setReturnValue(FeatureBarrier.initialize(executor, world, logical, original,
                    () -> status.runGenerationTask(executor, world, generator, templates, lighting, converter, original)));
    }
}
