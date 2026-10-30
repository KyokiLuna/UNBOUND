package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.world.ServerWorld;

/** Wires the rebase engine into the server lifecycle. Thin: all behaviour is in {@link RebaseEngine}. */
public final class FrameEvents {
    private FrameEvents() { }

    public static void register() {
        ServerWorldEvents.LOAD.register((server, world) -> RebaseEngine.recoverWorld(server, world));
        ServerTickEvents.END_WORLD_TICK.register(world -> RebaseEngine.of(world.getServer()).tick(world));
        ServerTickEvents.END_SERVER_TICK.register(dev.kyoki.unbound.gameplay.TeleportService::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var player = handler.getPlayer();
            if (dev.kyoki.unbound.gameplay.TeleportService.recover(player)) return;
            boolean returned = RebaseEngine.applyReturn(server, player);
            if (!returned && player.getWorld().getRegistryKey().equals(RebaseEngine.LIMBO)) {
                // Saved while parked and nothing says where to go back to: never strand a player in limbo.
                for (ServerWorld w : server.getWorlds()) {
                    if (RebaseEngine.isUnbound(w.getRegistryKey())) {
                        var spawn = w.getSpawnPos();
                        Unbound.LOGGER.warn("UNBOUND: {} was saved in limbo with no return record; sending them to the world spawn", player.getName().getString());
                        player.teleport(w, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, player.getYaw(), player.getPitch());
                        break;
                    }
                }
            }
            if (!returned) dev.kyoki.unbound.gameplay.GameplayAnchors.restoreLogin(player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            FrameRegistry.reset();
            dev.kyoki.unbound.gameplay.TeleportService.reset();
            dev.kyoki.unbound.gameplay.PortalTravel.reset();
        });
    }
}
