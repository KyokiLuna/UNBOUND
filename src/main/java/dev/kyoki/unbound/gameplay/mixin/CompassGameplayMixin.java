package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalCompasses;
import net.minecraft.entity.Entity;
import net.minecraft.item.CompassItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CompassItem.class)
public abstract class CompassGameplayMixin {
    @Shadow private void writeNbt(RegistryKey<World> dimension, BlockPos pos, NbtCompound nbt) { throw new AssertionError(); }
    @Redirect(method = "useOnBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/item/CompassItem;writeNbt(Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/nbt/NbtCompound;)V"), require = 2, expect = 2)
    private void unbound$bindExact(CompassItem compass, RegistryKey<World> dimension, BlockPos pos, NbtCompound nbt, ItemUsageContext context) {
        writeNbt(dimension, pos, nbt);
        LogicalCompasses.bind(context.getWorld(), pos, nbt);
    }
    @Inject(method = "inventoryTick", at = @At("HEAD"), cancellable = true)
    private void unbound$validateLogical(ItemStack stack, World world, Entity entity, int slot, boolean selected, CallbackInfo ci) {
        if (LogicalCompasses.tick(stack, world, entity)) ci.cancel();
    }
}
