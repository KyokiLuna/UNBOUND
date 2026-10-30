package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationEnvironment;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Generated self references belong to the logical dimension, independently of the storage chart. */
@Mixin(World.class)
public abstract class GenerationDimensionMixin {
    @Inject(method = "getRegistryKey", at = @At("RETURN"), cancellable = true)
    private void unbound$logicalGenerationDimension(CallbackInfoReturnable<RegistryKey<World>> result) {
        result.setReturnValue(GenerationEnvironment.dimension((World)(Object)this, result.getReturnValue()));
    }
}
