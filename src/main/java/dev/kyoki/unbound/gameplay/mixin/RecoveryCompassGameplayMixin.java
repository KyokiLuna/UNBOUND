package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalCompasses;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native recovery_compass is a plain Item and has no dedicated inventory tick implementation. */
@Mixin(Item.class)
public abstract class RecoveryCompassGameplayMixin {
    @Inject(method = "inventoryTick", at = @At("HEAD"))
    private void unbound$logicalRecoveryTarget(ItemStack stack, World world, Entity entity, int slot, boolean selected, CallbackInfo ci) {
        if ((Object)this == Items.RECOVERY_COMPASS) LogicalCompasses.tickRecovery(stack, world, entity);
    }
}
