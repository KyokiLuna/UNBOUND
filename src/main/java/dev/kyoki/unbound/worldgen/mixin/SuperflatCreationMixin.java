package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.SuperflatTerrain;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DimensionOptionsRegistryHolder.class)
abstract class SuperflatCreationMixin {
    @Inject(method = "with", at = @At("HEAD"), cancellable = true)
    private void unbound$editPlayedFlatWorld(DynamicRegistryManager manager, ChunkGenerator generator,
            CallbackInfoReturnable<DimensionOptionsRegistryHolder> result) {
        if (generator instanceof FlatChunkGenerator flat) {
            var edited = SuperflatTerrain.edit((DimensionOptionsRegistryHolder)(Object)this, flat);
            if (edited != null) result.setReturnValue(edited);
        }
    }
}
