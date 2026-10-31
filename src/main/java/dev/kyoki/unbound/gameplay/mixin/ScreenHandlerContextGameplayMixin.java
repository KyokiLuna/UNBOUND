package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalScreenHandlerContext;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ScreenHandlerContext.class)
interface ScreenHandlerContextGameplayMixin {
    @Inject(method = "create", at = @At("HEAD"), cancellable = true)
    private static void unbound$logicalContainerAnchor(World world, BlockPos position, CallbackInfoReturnable<ScreenHandlerContext> result) {
        ScreenHandlerContext logical = LogicalScreenHandlerContext.forWorld(world, position);
        if (logical != null) result.setReturnValue(logical);
    }
}
