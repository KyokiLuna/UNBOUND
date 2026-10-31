package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.PortalIgnition;
import net.minecraft.block.AbstractFireBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractFireBlock.class)
abstract class AbstractFireBlockGameplayMixin {
    @Inject(method = "isOverworldOrNether", at = @At("RETURN"), cancellable = true)
    private static void unbound$logicalPortalDimension(World world, CallbackInfoReturnable<Boolean> result) {
        if (PortalIgnition.isLogicalPortalDimension(world.getRegistryKey())) result.setReturnValue(true);
    }
}
