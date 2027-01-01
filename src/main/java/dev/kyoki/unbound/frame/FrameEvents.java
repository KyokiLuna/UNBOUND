package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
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
    // Only the original native player and world have a stale watch. Reconnects can reuse a UUID.
    private static final IdentityHashMap<ServerPlayerEntity, ServerWorld> HELD = new IdentityHashMap<>();
    private FrameEvents() { }

    public static boolean awaitingPlacement(ServerPlayerEntity player, ServerWorld world) {
        return HELD.get(player) == world;
    }

    public static void register() {
        ServerWorldEvents.LOAD.register((server, world) -> RebaseEngine.recoverWorld(server, world));
        ServerTickEvents.END_WORLD_TICK.register(world -> RebaseEngine.of(world.getServer()).tick(world));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (int remaining = JOINED.size(); remaining > 0; remaining--) {
                var player = JOINED.removeFirst();
                var held = HELD.remove(player);
                if (server.getPlayerManager().getPlayer(player.getUuid()) != player) continue;
                try {
                    restoreJoinedPlayer(server, player);
                } finally {
                    // Parking removes the inactive watch. Same-world placement and a refused
                    // transition need a native watch update even without a section change.
                    if (held != null && player.getServerWorld() == held && !player.isRemoved()
                            && server.getPlayerManager().getPlayer(player.getUuid()) == player)
                        held.getChunkManager().updatePosition(player);
                }
            }
            RebaseEngine.of(server).retryReturns();
            dev.kyoki.unbound.gameplay.TeleportService.tick(server);
        });
        // Fabric networking fires JOIN at PlayerManager:196, before playerMap insertion and
        // the captured original world's onPlayerConnected call at 215-219. Teleporting here
        // would let that later call add a parked player back to the old world's entity manager.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var player = handler.getPlayer();
            if (GameplayAnchors.needsLoginPlacement(player)) HELD.put(player, player.getServerWorld());
            JOINED.addLast(player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            JOINED.clear();
            HELD.clear();
            dev.kyoki.unbound.gameplay.UnboundPresets.reset();
            FrameRegistry.reset();
            dev.kyoki.unbound.pager.mc.PristineTerrainChunk.reset();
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
                if (RebaseEngine.isUnbound(w)) {
                    var spawn = w.getSpawnPos();
                    Unbound.LOGGER.warn("UNBOUND: {} was saved in limbo with no return record; sending them to the world spawn", player.getName().getString());
                    player.teleport(w, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, player.getYaw(), player.getPitch());
                    break;
                }
            }
        }
        if (!returned) {
            GameplayAnchors.restoreLogin(player);
            dev.kyoki.unbound.gameplay.UnboundPresets.enter(player);
        }
    }
}
