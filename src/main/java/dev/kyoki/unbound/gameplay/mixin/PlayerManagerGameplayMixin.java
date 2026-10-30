package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.GameplayAnchors;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerManager.class)
public abstract class PlayerManagerGameplayMixin {
    @Inject(method = "respawnPlayer", at = @At("HEAD"), cancellable = true)
    private void unbound$prepareLogicalRespawn(ServerPlayerEntity player, boolean alive, CallbackInfoReturnable<ServerPlayerEntity> ci) {
        if (GameplayAnchors.deferRespawn(player, alive)) ci.setReturnValue(player);
    }
}
