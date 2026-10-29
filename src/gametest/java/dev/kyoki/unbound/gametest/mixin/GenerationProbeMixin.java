package dev.kyoki.unbound.gametest.mixin;

import dev.kyoki.unbound.gametest.GenerationStageProbe;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LogicalChunkGenerator.class, remap = false)
public abstract class GenerationProbeMixin {
    @Inject(method = "carve", at = @At("TAIL"))
    private void unbound$carved(ChunkRegion region, long seed, NoiseConfig noise, BiomeAccess biomes,
            StructureAccessor structures, Chunk chunk, GenerationStep.Carver step, CallbackInfo ci) {
        GenerationStageProbe.capture("carvers", region.toServerWorld(), chunk);
    }
    @Inject(method = "generateFeatures", at = @At("HEAD"))
    private void unbound$beforeFeatures(StructureWorldAccess access, Chunk chunk, StructureAccessor structures, CallbackInfo ci) {
        if (access instanceof ChunkRegion region) GenerationStageProbe.capture("before-features", region.toServerWorld(), chunk);
    }
    @Inject(method = "generateFeatures", at = @At("TAIL"))
    private void unbound$afterFeatures(StructureWorldAccess access, Chunk chunk, StructureAccessor structures, CallbackInfo ci) {
        if (access instanceof ChunkRegion region) GenerationStageProbe.capture("after-features", region.toServerWorld(), chunk);
    }
}
