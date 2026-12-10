package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.worldgen.NativeNoiseHeightmaps;
import dev.kyoki.unbound.worldgen.NativeSolidCells;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(NoiseChunkGenerator.class)
abstract class NativeSolidCellFillMixin {
    @WrapOperation(method = "method_38332", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/NoiseChunkGenerator;populateNoise(Lnet/minecraft/world/gen/chunk/Blender;Lnet/minecraft/world/gen/StructureAccessor;Lnet/minecraft/world/gen/noise/NoiseConfig;Lnet/minecraft/world/chunk/Chunk;II)Lnet/minecraft/world/chunk/Chunk;"),
            require = 1, expect = 1, allow = 1)
    private Chunk unbound$noiseFill(NoiseChunkGenerator generator, Blender blender, StructureAccessor structures,
            NoiseConfig noise, Chunk target, int minimumCellY, int cellHeight, Operation<Chunk> original) {
        try (var fill = NativeSolidCells.open(blender, noise, target, minimumCellY, cellHeight)) {
            return original.call(generator, blender, structures, noise, target, minimumCellY, cellHeight);
        }
    }

    @WrapOperation(method = "populateNoise(Lnet/minecraft/world/gen/chunk/Blender;Lnet/minecraft/world/gen/StructureAccessor;Lnet/minecraft/world/gen/noise/NoiseConfig;Lnet/minecraft/world/chunk/Chunk;II)Lnet/minecraft/world/chunk/Chunk;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/Chunk;getHeightmap(Lnet/minecraft/world/Heightmap$Type;)Lnet/minecraft/world/Heightmap;"),
            require = 2, expect = 2, allow = 2)
    private Heightmap unbound$firstNoiseHeight(Chunk target, Heightmap.Type type, Operation<Heightmap> original,
            @Local ChunkNoiseSampler sampler) {
        return NativeNoiseHeightmaps.writer(target, type, original.call(target, type), sampler);
    }

    @WrapOperation(method = "populateNoise(Lnet/minecraft/world/gen/chunk/Blender;Lnet/minecraft/world/gen/StructureAccessor;Lnet/minecraft/world/gen/noise/NoiseConfig;Lnet/minecraft/world/chunk/Chunk;II)Lnet/minecraft/world/chunk/Chunk;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/chunk/ChunkNoiseSampler;sampleStartDensity()V"),
            require = 1, expect = 1, allow = 1)
    private void unbound$noiseSampler(ChunkNoiseSampler sampler, Operation<Void> original, @Local(argsOnly = true) Chunk target) {
        NativeSolidCells.attach(sampler, target);
        original.call(sampler);
    }

}
