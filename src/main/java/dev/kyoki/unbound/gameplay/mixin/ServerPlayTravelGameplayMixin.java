package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.TeleportService;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayTravelGameplayMixin {
    @Shadow public ServerPlayerEntity player;

    // After main-thread dispatch, invalid movement rejection and pending teleport handling.
    // A parked position is temporary. Never replay these moves at the real destination.
    @Inject(method = "onPlayerMove", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/server/network/ServerPlayNetworkHandler;clampHorizontal(D)D"),
            cancellable = true, require = 1, allow = 1)
    private void unbound$holdOnUnloadedFloor(PlayerMoveC2SPacket packet, CallbackInfo ci) {
        if (TeleportService.awaitingParkingTerrain(player)) ci.cancel();
    }
}
