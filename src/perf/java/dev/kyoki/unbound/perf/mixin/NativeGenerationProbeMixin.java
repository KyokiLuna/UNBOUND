package dev.kyoki.unbound.perf.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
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
abstract class NativeGenerationProbeMixin {
    @Inject(method = "runGenerationTask", at = @At("HEAD"))
    private void unbound$recordMeasuredGeneration(Executor executor, ServerWorld world, ChunkGenerator generator,
            StructureTemplateManager templates, ServerLightingProvider lighting,
            Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> full,
            List<Chunk> chunks, CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> result) {
        NativeGenerationProbe.generated(world, (ChunkStatus)(Object)this, chunks.get(chunks.size() / 2));
    }
}
