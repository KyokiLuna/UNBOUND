package dev.kyoki.unbound.network;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/** Captures authoritative positions on the server thread and sends exact values only when changed. */
public final class LogicalHudNetworking {
    public static final Identifier CHANNEL = new Identifier("unbound", "logical_position");
    private static final Map<UUID, LogicalHudPacket> LAST = new HashMap<>();

    private LogicalHudNetworking() { }

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (!RebaseEngine.isUnbound(world.getRegistryKey())) return;
            for (ServerPlayerEntity player : world.getPlayers()) send(player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> LAST.remove(handler.player.getUuid()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> LAST.clear());
    }

    public static LogicalHudPacket capture(ServerPlayerEntity player) {
        var live = RebaseEngine.of(player.getServer()).frameOf(player.getServerWorld());
        if (live == null) throw new IllegalArgumentException("No logical frame for player");
        var frame = live.state();
        return new LogicalHudPacket(GameplayPosition.capture(frame.space(), frame.origin().sectorX(), frame.ySector(), frame.origin().sectorZ(),
                player.getX(), player.getY(), player.getZ()));
    }

    public static void send(ServerPlayerEntity player) {
        if (player.networkHandler == null || !ServerPlayNetworking.canSend(player, CHANNEL)) return;
        var packet = capture(player);
        if (packet.equals(LAST.get(player.getUuid()))) return;
        var buffer = PacketByteBufs.create();
        packet.write(buffer);
        ServerPlayNetworking.send(player, CHANNEL, buffer);
        LAST.put(player.getUuid(), packet);
    }
}
