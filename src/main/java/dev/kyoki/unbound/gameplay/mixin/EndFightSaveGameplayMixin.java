package dev.kyoki.unbound.gameplay.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.gameplay.LogicalEndFight;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.SaveProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerWorld.class)
abstract class EndFightSaveGameplayMixin {
    @WrapOperation(method = "saveLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/SaveProperties;setDragonFight(Lnet/minecraft/entity/boss/dragon/EnderDragonFight$Data;)V"),
            require = 1, expect = 1)
    private void unbound$saveFight(SaveProperties properties, EnderDragonFight.Data data, Operation<Void> original) {
        var nativeData = LogicalEndFight.saveLevel((ServerWorld)(Object)this, data);
        if (nativeData != null) original.call(properties, nativeData);
    }
}
