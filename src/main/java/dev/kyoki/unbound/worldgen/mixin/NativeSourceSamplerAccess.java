package dev.kyoki.unbound.worldgen.mixin;

import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(NoiseChunkGenerator.class)
public interface NativeSourceSamplerAccess {
    @Invoker("createChunkNoiseSampler")
    ChunkNoiseSampler unbound$privateSourceSampler(Chunk target, StructureAccessor structures,
                                                  Blender blender, NoiseConfig noise);
}
