package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeStructureMetadata;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ChunkGenerator.class)
public abstract class StructureMetadataPrefixMixin {
    @Redirect(method = "generateFeatures", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
    private int unbound$nativeMetadataPrefix(int nativeSteps, int configuredSteps, StructureWorldAccess world,
            Chunk chunk, StructureAccessor structures) {
        return NativeStructureMetadata.limit((ChunkGenerator)(Object)this, world, Math.max(nativeSteps, configuredSteps));
    }
}
