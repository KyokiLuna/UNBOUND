package dev.kyoki.unbound.network;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.command.TeleportCommand;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

/** One paste per connection. Network callbacks never parse coordinates or mutate gameplay. */
public final class CoordinatePasteNetworking {
    public static final Identifier CHANNEL = new Identifier("unbound", "coordinate_paste_v1");
    public static final int START = 0, PAGE = 1, CANCEL = 2;
    public static final long TIMEOUT = TimeUnit.SECONDS.toNanos(30);
    private static final Map<ServerPlayNetworkHandler, Session> ACTIVE = new HashMap<>();

    private static final class Session {
        final UUID id;
        final ServerPlayerEntity player;
        final ServerWorld world;
        final CoordinateUpload upload;
        long last = System.nanoTime();

        Session(UUID id, ServerPlayerEntity player) {
            this.id = id;
            this.player = player;
            world = player.getServerWorld();
            upload = new CoordinateUpload(id, Path.of(System.getProperty("java.io.tmpdir")), Util.getIoWorkerExecutor());
        }

        boolean current(MinecraftServer server, ServerPlayNetworkHandler handler) {
            return handler.isConnectionOpen() && handler.player == player && player.networkHandler == handler
                    && player.getServerWorld() == world
                    && server.getPlayerManager().getPlayer(player.getUuid()) == player
                    && TeleportCommand.allowed(player.getCommandSource())
                    && System.nanoTime() - last < TIMEOUT;
        }
    }

    private CoordinatePasteNetworking() { }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(CHANNEL, (server, player, handler, buffer, response) -> {
            try {
                int op = buffer.readUnsignedByte();
                if (op == PAGE) {
                    var frame = CoordinateUpload.read(buffer);
                    server.execute(() -> accept(server, handler, frame));
                } else if ((op == START || op == CANCEL) && buffer.readableBytes() == 16) {
                    var id = buffer.readUuid();
                    server.execute(() -> {
                        if (op == START) start(server, handler, player, id);
                        else {
                            var session = ACTIVE.get(handler);
                            if (session != null && session.id.equals(id)) remove(handler);
                        }
                    });
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException | io.netty.handler.codec.DecoderException badFrame) {
                // Malformed or truncated input earns no credit. An abandoned session expires.
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> remove(handler));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (var handler : java.util.List.copyOf(ACTIVE.keySet())) remove(handler);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ACTIVE.isEmpty()) return;
            for (var handler : java.util.List.copyOf(ACTIVE.keySet())) {
                var session = ACTIVE.get(handler);
                if (session != null && !session.current(server, handler)) reject(handler, session);
            }
        });
    }

    private static void start(MinecraftServer server, ServerPlayNetworkHandler handler, ServerPlayerEntity player, UUID id) {
        if (handler.player != player || player.networkHandler != handler || !handler.isConnectionOpen()
                || server.getPlayerManager().getPlayer(player.getUuid()) != player
                || !ServerPlayNetworking.canSend(player, CHANNEL)) return;
        if (!TeleportCommand.allowed(player.getCommandSource())) {
            player.sendMessage(Text.literal("Pasting coordinates requires teleport permission."), true);
            reply(player, id, null);
            return;
        }
        remove(handler);
        var session = new Session(id, player);
        ACTIVE.put(handler, session);
        reply(player, id, session.upload.credit());
    }

    private static void accept(MinecraftServer server, ServerPlayNetworkHandler handler, CoordinateUpload.Frame frame) {
        var session = ACTIVE.get(handler);
        if (session == null || !session.id.equals(frame.page().transfer())) return;
        if (!session.current(server, handler)) { reject(handler, session); return; }
        try {
            var future = session.upload.accept(frame);
            session.last = System.nanoTime();
            future.whenCompleteAsync((point, failure) -> {
                if (ACTIVE.get(handler) != session) return;
                if (failure != null || !session.current(server, handler)) { reject(handler, session); return; }
                if (point.isEmpty()) {
                    reply(session.player, session.id, session.upload.credit());
                    return;
                }
                remove(handler);
                reply(session.player, session.id, null);
                try {
                    TeleportCommand.travel(session.player.getCommandSource(), point.orElseThrow());
                } catch (IllegalArgumentException | ArithmeticException invalid) {
                    session.player.sendMessage(Text.literal("Invalid logical destination."), true);
                }
            }, server);
        } catch (RuntimeException invalid) {
            reject(handler, session);
        }
    }

    private static void reply(ServerPlayerEntity player, UUID id, UUID credit) {
        var reply = PacketByteBufs.create();
        reply.writeUuid(id);
        if (credit != null) reply.writeUuid(credit);
        ServerPlayNetworking.send(player, CHANNEL, reply);
    }

    private static void reject(ServerPlayNetworkHandler handler, Session session) {
        remove(handler);
        if (handler.isConnectionOpen() && handler.player == session.player && session.player.networkHandler == handler) {
            reply(session.player, session.id, null);
            session.player.sendMessage(Text.literal("Coordinate transfer cancelled."), true);
        }
    }

    private static void remove(ServerPlayNetworkHandler handler) {
        var old = ACTIVE.remove(handler);
        if (old != null) {
            try { old.upload.close(); }
            catch (java.io.UncheckedIOException failure) { Unbound.LOGGER.warn("Failed to close coordinate upload", failure); }
        }
    }
}
