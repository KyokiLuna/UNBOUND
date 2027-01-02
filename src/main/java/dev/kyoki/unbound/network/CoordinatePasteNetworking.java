package dev.kyoki.unbound.network;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.command.TeleportCommand;
import java.nio.file.Path;
import java.util.IdentityHashMap;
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
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

/** One paste per connection. Network callbacks never parse coordinates or mutate gameplay. */
public final class CoordinatePasteNetworking {
    public static final Identifier CHANNEL = new Identifier("unbound", "coordinate_paste_v2");
    public static final int START = 0, PAGE = 1, CANCEL = 2;
    public static final long TIMEOUT = TimeUnit.SECONDS.toNanos(30);
    private static final Map<ServerPlayNetworkHandler, PasteSession> ACTIVE = new IdentityHashMap<>();

    private CoordinatePasteNetworking() { }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(CHANNEL, (server, player, handler, buffer, response) -> {
            try {
                int op = buffer.readUnsignedByte();
                if (op == PAGE) {
                    var frame = CoordinateUpload.read(buffer);
                    server.execute(() -> {
                        var session = ACTIVE.get(handler);
                        if (session != null) session.accept(frame, server);
                    });
                } else if (op == START) {
                    var request = CoordinateUpload.Start.read(buffer);
                    server.execute(() -> start(server, handler, player, request));
                } else if (op == CANCEL && buffer.readableBytes() == 16) {
                    var id = buffer.readUuid();
                    server.execute(() -> {
                        var session = ACTIVE.get(handler);
                        // A correction can reach the client before END_SERVER_TICK checks
                        // the retired view. Let check() finish that transfer with its
                        // terminal rejection. Only a still-current cancel closes silently.
                        if (session != null && session.id().equals(id) && session.check()) remove(handler);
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
            for (var session : java.util.List.copyOf(ACTIVE.values())) session.check();
        });
    }

    private static boolean connected(MinecraftServer server, ServerPlayNetworkHandler handler, ServerPlayerEntity player) {
        return handler.isConnectionOpen() && handler.player == player && player.networkHandler == handler
                && server.getPlayerManager().getPlayer(player.getUuid()) == player;
    }

    private static void start(MinecraftServer server, ServerPlayNetworkHandler handler, ServerPlayerEntity player,
            CoordinateUpload.Start request) {
        if (!connected(server, handler, player) || !ServerPlayNetworking.canSend(player, CHANNEL)) return;
        UUID id = request.transfer();
        var previous = ACTIVE.get(handler);
        if (previous != null && previous.id().equals(id)) return; // A duplicate cannot grant a second credit.
        if (!TeleportCommand.allowed(player.getCommandSource())) {
            player.sendMessage(Text.literal("Pasting coordinates requires teleport permission."), true);
            reply(player, id, null);
            return;
        }
        // Reject a delayed START without displacing a paste already running in the new view.
        if (!LogicalHudNetworking.currentView(player, request.view())) {
            player.sendMessage(Text.literal("Position changed. Confirm the paste again."), true);
            reply(player, id, null);
            return;
        }
        remove(handler);
        var world = player.getServerWorld();
        var upload = new CoordinateUpload(id, Path.of(System.getProperty("java.io.tmpdir")), Util.getIoWorkerExecutor());
        var session = new PasteSession(upload, () -> connected(server, handler, player)
                && player.getServerWorld() == world && TeleportCommand.allowed(player.getCommandSource())
                && LogicalHudNetworking.currentView(player, request.view()), System::nanoTime,
                credit -> reply(player, id, credit), target -> {
                    ACTIVE.remove(handler);
                    if (!connected(server, handler, player)) return;
                    reply(player, id, null);
                    if (target.isEmpty()) {
                        player.sendMessage(Text.literal("Coordinate transfer cancelled."), true);
                        return;
                    }
                    try {
                        TeleportCommand.travel(player.getCommandSource(), target.orElseThrow());
                    } catch (IllegalArgumentException | ArithmeticException invalid) {
                        player.sendMessage(Text.literal("Invalid logical destination."), true);
                    }
                });
        ACTIVE.put(handler, session);
        session.start();
    }

    private static void reply(ServerPlayerEntity player, UUID id, UUID credit) {
        var reply = PacketByteBufs.create();
        reply.writeUuid(id);
        if (credit != null) reply.writeUuid(credit);
        ServerPlayNetworking.send(player, CHANNEL, reply);
    }

    private static void remove(ServerPlayNetworkHandler handler) {
        var old = ACTIVE.remove(handler);
        if (old != null) {
            try { old.close(); }
            catch (java.io.UncheckedIOException failure) { Unbound.LOGGER.warn("Failed to close coordinate upload", failure); }
        }
    }
}
