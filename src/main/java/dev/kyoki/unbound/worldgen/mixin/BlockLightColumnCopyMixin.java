package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightColumns;
import net.minecraft.world.chunk.light.BlockLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockLightStorage.Data.class)
abstract class BlockLightColumnCopyMixin {
    @Inject(method = "copy()Lnet/minecraft/world/chunk/light/BlockLightStorage$Data;", at = @At("RETURN"))
    private void unbound$copyColumns(CallbackInfoReturnable<BlockLightStorage.Data> result) {
        GenerationLightColumns.copied(this, result.getReturnValue());
    }
}
