package dev.kyoki.unbound.worldgen.mixin;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.worldgen.LogicalBlending;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureTemplateManager;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ChunkStatus.class)
public abstract class ProjectedBlenderMixin {
    @Redirect(method = {"method_38284", "method_38285"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/gen/chunk/Blender;getBlender(Lnet/minecraft/world/ChunkRegion;)Lnet/minecraft/world/gen/chunk/Blender;"))
    private static Blender unbound$projectedBlender(ChunkRegion region, ChunkStatus status, Executor executor,
            ServerWorld world, ChunkGenerator generator, StructureTemplateManager templates, ServerLightingProvider lighting,
            Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter, List<Chunk> chunks, Chunk chunk) {
        return LogicalBlending.forStage(region, generator, chunk);
    }

    @Redirect(method = "method_38282", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/gen/chunk/Blender;createCarvingMasks(Lnet/minecraft/world/StructureWorldAccess;Lnet/minecraft/world/chunk/ProtoChunk;)V"))
    private static void unbound$projectedCarvingMasks(StructureWorldAccess region, ProtoChunk target,
            ChunkStatus status, ServerWorld world, ChunkGenerator generator, List<Chunk> chunks, Chunk chunk) {
        LogicalBlending.carvingMasks(region, generator, target);
    }
}
