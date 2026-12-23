package dev.kyoki.unbound.client;

import dev.kyoki.unbound.network.CoordinatePasteNetworking;
import dev.kyoki.unbound.network.CoordinateUpload;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

/** Start only after an explicit confirmation. The client thread owns session changes. */
final class CoordinatePasteClient {
    private static CoordinatePasteClient active;
    private final ClientPlayNetworkHandler connection;
    private final ClientPlayerEntity player;
    private final ClientWorld world;
    private final UUID view;
    private final HudPageTransport.Sender sender;
    private long last = System.nanoTime();
    private boolean reading, sentLast;

    private CoordinatePasteClient(MinecraftClient client, GameplayPosition point, UUID view) throws IOException {
        this.view = view;
        connection = client.getNetworkHandler();
        player = client.player;
        world = client.world;
        sender = new HudPageTransport.Sender(new LogicalHudPacket(point));
    }

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(CoordinatePasteNetworking.CHANNEL, (client, handler, buf, response) -> {
            if (buf.readableBytes() != 16 && buf.readableBytes() != 32) return;
            UUID id = buf.readUuid();
            UUID credit = buf.isReadable() ? buf.readUuid() : null;
            client.execute(() -> {
                var current = active;
                if (current == null || handler != current.connection || !current.sender.id().equals(id)) return;
                if (credit == null) current.close();
                else current.next(client, credit);
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (active != null && active.connection == handler) active.close();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (active != null && !active.current(client)) active.cancel(client);
        });
    }

    static void start(MinecraftClient client, GameplayPosition point, UUID view) {
        if (client.player == null || UnboundClient.liveConnection(client) == null) return;
        if (view == null || !view.equals(UnboundClient.currentView(client))) {
            client.player.sendMessage(Text.literal("Position changed. Confirm the paste again."), true);
            return;
        }
        if (!ClientPlayNetworking.canSend(CoordinatePasteNetworking.CHANNEL)) {
            client.player.sendMessage(Text.literal("Coordinate paste needs matching client and server versions."), true);
            return;
        }
        if (active != null) {
            client.player.sendMessage(Text.literal("A coordinate transfer is already running."), true);
            return;
        }
        try {
            active = new CoordinatePasteClient(client, point, view);
            active.signal(CoordinatePasteNetworking.START);
        } catch (IOException | RuntimeException failure) {
            if (active != null) active.close();
            client.player.sendMessage(Text.literal("Could not start coordinate transfer."), true);
        }
    }

    private boolean current(MinecraftClient client) {
        return client.player == player && client.world == world && UnboundClient.liveConnection(client) == connection
                && view.equals(UnboundClient.currentView(client))
                && System.nanoTime() - last < CoordinatePasteNetworking.TIMEOUT;
    }

    private void signal(int op) {
        var message = PacketByteBufs.create();
        message.writeByte(op);
        if (op == CoordinatePasteNetworking.START) new CoordinateUpload.Start(sender.id(), view).write(message);
        else message.writeUuid(sender.id());
        ClientPlayNetworking.send(CoordinatePasteNetworking.CHANNEL, message);
    }

    private void next(MinecraftClient client, UUID credit) {
        if (reading || sentLast || !current(client)) { cancel(client); return; }
        reading = true;
        last = System.nanoTime();
        CompletableFuture.supplyAsync(() -> {
            try { return sender.next(); }
            catch (IOException failure) { throw new UncheckedIOException(failure); }
        }, Util.getIoWorkerExecutor()).whenCompleteAsync((page, failure) -> {
            if (active != this) return;
            reading = false;
            if (failure != null || !current(client)) { cancel(client); return; }
            sentLast = page.next() == null;
            var message = PacketByteBufs.create();
            message.writeByte(CoordinatePasteNetworking.PAGE);
            CoordinateUpload.write(message, credit, page);
            ClientPlayNetworking.send(CoordinatePasteNetworking.CHANNEL, message);
        }, client);
    }

    private void cancel(MinecraftClient client) {
        close();
        if (UnboundClient.liveConnection(client) == connection && client.player == player) {
            signal(CoordinatePasteNetworking.CANCEL);
            player.sendMessage(Text.literal("Coordinate transfer interrupted."), true);
        }
    }

    private void close() {
        active = null;
        try { sender.close(); }
        catch (IOException failure) { dev.kyoki.unbound.Unbound.LOGGER.warn("Coordinate transfer cleanup failed", failure); }
    }
}
