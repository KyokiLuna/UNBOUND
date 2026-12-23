package dev.kyoki.unbound.network;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.PlayerPositionAuthority;
import java.io.IOException;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.packet.Packet;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/** Stream an immutable origin once per frame; walking changes only bounded native displacements. */
public final class LogicalHudNetworking {
    public static final Identifier MODE = new Identifier("unbound", "dimension_mode");
    public static final Identifier CHANNEL = new Identifier("unbound", "logical_position");
    public static final Identifier PAGE = new Identifier("unbound", "logical_position_page");
    public static final Identifier INVALIDATE = new Identifier("unbound", "logical_position_invalidate");
    public static final Identifier ACK = new Identifier("unbound", "logical_position_ack");
    private static final HudStreams<ServerPlayNetworkHandler> STREAMS = new HudStreams<>();

    private LogicalHudNetworking() { }

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (RebaseEngine.isUnbound(world)) for (var player : world.getPlayers()) send(player);
        });
        ServerPlayNetworking.registerGlobalReceiver(MODE, (server, player, handler, buffer, response) -> {
            if (buffer.readableBytes() != 16) return;
            var token = buffer.readUuid();
            server.execute(() -> {
                if (!handler.isConnectionOpen() || handler.player.networkHandler != handler
                        || !ServerPlayNetworking.canSend(handler.player, MODE)) return;
                var world = handler.player.getServerWorld();
                var reply = PacketByteBufs.create();
                reply.writeUuid(token);
                reply.writeIdentifier(world.getRegistryKey().getValue());
                reply.writeBoolean(RebaseEngine.isUnbound(world));
                ServerPlayNetworking.send(handler.player, MODE, reply);
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(ACK, (server, player, handler, buffer, response) -> {
            if (buffer.readableBytes() != 32) return;
            var origin = buffer.readUuid();
            var cursor = buffer.readUuid();
            server.execute(() -> {
                if (handler.isConnectionOpen() && handler.player.networkHandler == handler)
                    STREAMS.ack(handler, origin, cursor);
            });
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> STREAMS.disconnect(handler));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> STREAMS.close());
    }

    /** Send on the same ordered play connection before vanilla can change the client pose. */
    public static void beforePacket(ServerPlayNetworkHandler handler, Packet<?> packet) {
        if (!HudStreams.placesPlayer(packet)) return;
        var server = handler.player.getServer();
        if (server == null) return;
        if (!server.isOnThread()) {
            // Non-vanilla off-thread senders cannot touch the server-owned stream table.
            Unbound.LOGGER.warn("Off-thread native player placement, HUD ordering cannot be guaranteed");
            server.execute(() -> retire(handler, packet));
            return;
        }
        retire(handler, packet);
    }

    private static void retire(ServerPlayNetworkHandler handler, Packet<?> packet) {
        boolean negotiated = handler.player.networkHandler == handler && handler.isConnectionOpen()
                && ServerPlayNetworking.canSend(handler.player, INVALIDATE);
        var change = STREAMS.beforePlacement(handler, packet, negotiated);
        if (change == null || !negotiated) return;
        var message = PacketByteBufs.create();
        change.write(message);
        ServerPlayNetworking.send(handler.player, INVALIDATE, message);
    }

    static boolean currentView(ServerPlayerEntity player, java.util.UUID view) {
        var world = player.getServerWorld();
        if (!RebaseEngine.isUnbound(world)) return false;
        var live = RebaseEngine.of(player.getServer()).frameOf(world);
        if (live == null) return false;
        var frame = live.state();
        return STREAMS.current(player.networkHandler, view, frame, PlayerPositionAuthority.boundOrigin(player, frame));
    }

    public static LogicalHudPacket capture(ServerPlayerEntity player) {
        var frame = RebaseEngine.of(player.getServer()).frameOf(player.getServerWorld()).state();
        return new LogicalHudPacket(PlayerPositionAuthority.capture(player, frame));
    }

    public static void send(ServerPlayerEntity player) {
        var handler = player.networkHandler;
        if (handler == null || handler.player != player || !handler.isConnectionOpen()
                || !ServerPlayNetworking.canSend(player, PAGE) || !ServerPlayNetworking.canSend(player, CHANNEL)) return;
        var frame = RebaseEngine.of(player.getServer()).frameOf(player.getServerWorld()).state();
        HudStreams.Session session;
        try {
            session = STREAMS.open(handler, frame, PlayerPositionAuthority.boundOrigin(player, frame));
        } catch (IOException failure) {
            Unbound.LOGGER.error("Could not start logical HUD stream", failure);
            return;
        }
        if (session.failed) return;
        var local = new HudPageTransport.Local(session.transfer, player.getX(), player.getY(), player.getZ());
        if (!local.equals(session.last)) {
            var buffer = PacketByteBufs.create();
            local.write(buffer);
            ServerPlayNetworking.send(player, CHANNEL, buffer);
            session.last = local;
        }
        if (session.ready == null || !session.ready.isDone()) return;
        try {
            var page = session.ready.join();
            var buffer = PacketByteBufs.create();
            page.write(buffer);
            ServerPlayNetworking.send(player, PAGE, buffer);
            session.sent(page);
        } catch (RuntimeException failure) {
            session.failed = true;
            session.close();
            Unbound.LOGGER.error("Logical HUD stream failed; reconnect or change frame to retry", failure);
        }
    }
}
