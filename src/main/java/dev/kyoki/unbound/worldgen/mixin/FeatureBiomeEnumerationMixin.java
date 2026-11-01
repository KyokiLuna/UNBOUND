package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.FeatureBiomeView;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ChunkGenerator.class)
public abstract class FeatureBiomeEnumerationMixin {
    @Redirect(method = "method_39787", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/StructureWorldAccess;getChunk(II)Lnet/minecraft/world/chunk/Chunk;"))
    private static Chunk unbound$enumerateBiomes(StructureWorldAccess world, int x, int z) {
        return FeatureBiomeView.lookup(world, x, z);
    }
}
