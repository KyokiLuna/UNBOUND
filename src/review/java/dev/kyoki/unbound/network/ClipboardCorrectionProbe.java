package dev.kyoki.unbound.network;

import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.UUID;
import net.minecraft.server.network.ServerPlayerEntity;

/** Exercise actual placement packets. The normal client must acknowledge each new view. */
public final class ClipboardCorrectionProbe {
    private ClipboardCorrectionProbe() { }

    public static void check(ServerPlayerEntity player, GameplayPosition position, UUID view, boolean correct) {
        if (player == null || !LogicalHudNetworking.currentView(player, view)
                || !position.equals(TeleportService.position(player)) || TeleportService.hasPending(player))
            throw new IllegalStateException("Expected the acknowledged exact paste view");
        if (correct) {
            player.networkHandler.requestTeleport(player.getX(), player.getY(), player.getZ(),
                    player.getYaw(), player.getPitch());
            if (LogicalHudNetworking.currentView(player, view))
                throw new IllegalStateException("Server retained paste authority after placement");
        }
    }
}
