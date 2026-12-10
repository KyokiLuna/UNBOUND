package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(NoiseChunkGenerator.class)
public abstract class NativeCarverSettingsMixin {
    @WrapOperation(method = "carve", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/ChunkRegion;getChunk(II)Lnet/minecraft/world/chunk/Chunk;"),
            require = 1, expect = 1, allow = 1)
    private Chunk unbound$carverSettings(ChunkRegion region, int x, int z, Operation<Chunk> original) {
        var carrier = GenerationRawSource.carverSettingsCarrier(region, x, z);
        return carrier == null ? original.call(region, x, z) : carrier;
    }
}
