package dev.kyoki.unbound.worldgen.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.worldgen.FeatureBarrier;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.CanonicalLighting;
import dev.kyoki.unbound.worldgen.GenerationLightRestore;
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
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkStatus.class)
public abstract class ChunkStatusFeatureBarrierMixin {
    @Inject(method = "runLoadTask", at = @At("HEAD"), cancellable = true)
    private void unbound$captureLightRestore(ServerWorld world, StructureTemplateManager templates, ServerLightingProvider lighting,
            Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter, Chunk chunk,
            CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> cir) {
        ChunkStatus status = (ChunkStatus)(Object)this;
        if (status != ChunkStatus.LIGHT || GenerationLightRestore.loading()) return;
        if (world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator logical)
            cir.setReturnValue(GenerationLightRestore.load(logical.context(), () -> status.runLoadTask(world, templates, lighting, converter, chunk)));
    }

    @Inject(method = "runGenerationTask", at = @At("HEAD"), cancellable = true)
    private void unbound$mergeBeforeLight(Executor executor, ServerWorld world, ChunkGenerator generator, StructureTemplateManager templates,
            ServerLightingProvider lighting, Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter,
            List<Chunk> original, CallbackInfoReturnable<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> cir) {
        ChunkStatus status = (ChunkStatus)(Object)this;
        if (!(generator instanceof LogicalChunkGenerator logical)) return;
        if (FeatureBarrier.interceptFeatures(status)
                || FeatureBarrier.interceptReferences(status) && logical.projectedBiomes(logical.context(), original.get(original.size() / 2))) {
            GenerationContext captured = logical.context();
            cir.setReturnValue(FeatureBarrier.generateFeatures(captured,
                    () -> status.runGenerationTask(executor, world, generator, templates, lighting, converter, original)));
        } else if (FeatureBarrier.intercept(status)) {
            cir.setReturnValue(FeatureBarrier.initialize(executor, world, logical, original,
                    () -> status.runGenerationTask(executor, world, generator, templates, lighting, converter, original)));
        } else if (status == ChunkStatus.LIGHT) {
            GenerationContext active = GenerationContext.current();
            if (active == null || active.generator() != logical) {
                GenerationContext captured = logical.context();
                if (CanonicalLighting.needsProjection(captured, original.get(original.size() / 2)) || CanonicalLighting.extensionTerrain(captured, original.get(original.size() / 2)))
                    cir.setReturnValue(captured.call(() -> status.runGenerationTask(executor, world, generator, templates, lighting, converter, original)));
            }
        }
    }

    @Redirect(method = "getLightingFuture", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerLightingProvider;light(Lnet/minecraft/world/chunk/Chunk;Z)Ljava/util/concurrent/CompletableFuture;"))
    private static CompletableFuture<Chunk> unbound$completeSourceLight(ServerLightingProvider lighting, Chunk chunk, boolean excludeBlocks) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return lighting.light(chunk, excludeBlocks);
        return dev.kyoki.unbound.pager.mc.CanonicalSkyLight.fresh(lighting, chunk, context,
                source -> unbound$sourceLight(lighting, chunk, excludeBlocks, context, source));
    }

    private static CompletableFuture<Chunk> unbound$sourceLight(ServerLightingProvider lighting, Chunk chunk, boolean excludeBlocks,
            GenerationContext context, CanonicalLighting.Snapshot supplied) {
        dev.kyoki.unbound.pager.mc.CanonicalSkyLight.enqueue(lighting, chunk, context.frame());
        if (GenerationLightRestore.loading()) {
            if (excludeBlocks) return dev.kyoki.unbound.pager.mc.CanonicalSavedLight.restore(lighting, chunk, context.frame(), () -> lighting.light(chunk, true));
            return lighting.light(chunk, excludeBlocks);
        }
        if (CanonicalLighting.layeredSky(context, chunk)) return lighting.light(chunk, excludeBlocks);
        // Domain hooks already enforce dark exterior SKY. Importing extension zeros here would
        // overwrite legitimate lateral light from live edited neighbors after native propagation.
        if (CanonicalLighting.nativeCompleteBand(lighting, context, chunk)) return lighting.light(chunk, excludeBlocks);
        if (CanonicalLighting.extensionOnly(context, chunk)) {
            CanonicalLighting.prepareExtensions(lighting, context, chunk);
            GenerationLightRestore.reconcileProjectedBlockLight(lighting, chunk);
            return lighting.light(chunk, true);
        }
        if (!CanonicalLighting.needsSourceLight(lighting, context, chunk)) return lighting.light(chunk, excludeBlocks);
        CanonicalLighting.Snapshot source = supplied != null ? supplied : context.generator().canonicalLighting(chunk.getPos().x, chunk.getPos().z);
        source.projectTo(lighting, context, chunk);
        return lighting.light(chunk, true);
    }
}
