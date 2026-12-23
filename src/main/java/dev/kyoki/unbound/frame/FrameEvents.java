package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import java.util.ArrayDeque;
import java.util.ArrayList;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/** Wires the rebase engine into the server lifecycle. Thin: all behaviour is in {@link RebaseEngine}. */
public final class FrameEvents {
    private static final ArrayDeque<ServerPlayerEntity> JOINED = new ArrayDeque<>();
    private FrameEvents() { }

    public static void register() {
        ServerWorldEvents.LOAD.register((server, world) -> RebaseEngine.recoverWorld(server, world));
        ServerTickEvents.END_WORLD_TICK.register(world -> RebaseEngine.of(world.getServer()).tick(world));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var ready = new ArrayList<>(JOINED);
            JOINED.clear();
            for (ServerPlayerEntity player : ready)
                if (server.getPlayerManager().getPlayer(player.getUuid()) == player) restoreJoinedPlayer(server, player);
            RebaseEngine.of(server).retryReturns();
            dev.kyoki.unbound.gameplay.TeleportService.tick(server);
        });
        // Fabric networking fires JOIN at PlayerManager:196, before playerMap insertion and
        // the captured original world's onPlayerConnected call at 215-219. Teleporting here
        // would let that later call add a parked player back to the old world's entity manager.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> JOINED.addLast(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            JOINED.clear();
            dev.kyoki.unbound.gameplay.UnboundPresets.reset();
            FrameRegistry.reset();
            dev.kyoki.unbound.pager.mc.CanonicalStorageBootstrap.reset();
            dev.kyoki.unbound.gameplay.TeleportService.reset();
            dev.kyoki.unbound.gameplay.PortalTravel.reset();
            RebaseEngine.close(server);
        });
    }

    private static void restoreJoinedPlayer(MinecraftServer server, ServerPlayerEntity player) {
        if (RebaseEngine.of(server).holdRebaseJoin(player)) return;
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
        if (!returned) {
            dev.kyoki.unbound.gameplay.GameplayAnchors.restoreLogin(player);
            dev.kyoki.unbound.gameplay.UnboundPresets.enter(player);
        }
    }
}
