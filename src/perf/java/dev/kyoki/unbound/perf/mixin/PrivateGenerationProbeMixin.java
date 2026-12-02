package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.NativeStructureMetadata;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.concurrent.Executor;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Includes work which the production private-stage path performs outside ChunkStatus tasks. */
@Mixin(LogicalChunkGenerator.class)
abstract class PrivateGenerationProbeMixin {
    @Inject(method = "populateNoise", at = @At("HEAD"))
    private void unbound$privateNoise(Executor executor, Blender blender, NoiseConfig noise, StructureAccessor structures, Chunk chunk, CallbackInfoReturnable<?> result) {
        if (GenerationRawSource.active()) NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "private_noise", chunk);
    }

    @Inject(method = "populateBiomes", at = @At("HEAD"))
    private void unbound$privateBiomes(Executor executor, NoiseConfig noise, Blender blender, StructureAccessor structures,
            Chunk chunk, CallbackInfoReturnable<?> result) {
        if (GenerationRawSource.active()) NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "private_biomes", chunk);
    }

    @Inject(method = "runNativeFeatures", at = @At("HEAD"), remap = false)
    private void unbound$privateFeatures(GenerationContext context, ChunkRegion region, Chunk chunk, CallbackInfo result) {
        var generator = (LogicalChunkGenerator)(Object)this;
        // The other caller runs a bounded structure-metadata prefix, not a complete feature recipe.
        if (NativeStructureMetadata.limit(generator, region, Integer.MAX_VALUE) == Integer.MAX_VALUE)
            NativeGenerationProbe.generatedPrivate(generator, "private_features", chunk);
    }

    @Inject(method = "unpublishedWindow", at = @At("HEAD"))
    private void unbound$privateWindow(CallbackInfoReturnable<?> result) {
        NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "private_window");
    }

    @Inject(method = "canonicalLighting", at = @At("HEAD"), remap = false)
    private void unbound$sourceLightRequest(CallbackInfoReturnable<?> result) {
        NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "private_source_light_request");
    }

    @Inject(method = "finishFeatureTerrain", at = @At("RETURN"), remap = false)
    private void unbound$gpuApplied(GenerationContext context, Chunk chunk, VerticalTerrain.Sample[] prepared, CallbackInfo result) {
        if (prepared != null) NativeGenerationProbe.generatedPrivate((LogicalChunkGenerator)(Object)this, "gpu_terrain");
    }
}
