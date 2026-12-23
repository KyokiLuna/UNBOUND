package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import static dev.kyoki.unbound.network.CoordinatePasteNetworking.*;

import com.mojang.authlib.GameProfile;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.network.CoordinateUpload;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.CustomPayloadC2SPacket;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;

/** A captured connection drives the real Fabric receiver and server-side travel path. */
final class CoordinatePasteReplay extends ClientConnection {
    private record Reply(UUID transfer, UUID credit) { }
    private final ArrayDeque<Reply> replies = new ArrayDeque<>();
    private final TestContext context;
    private ServerPlayerEntity player;
    private GameplayPosition initial, target;
    private int permission, sent;
    private CompletableFuture<List<HudPageTransport.Page>> prepared;

    CoordinatePasteReplay(TestContext context) {
        super(NetworkSide.SERVERBOUND);
        this.context = context;
    }

    @Override public boolean isOpen() { return true; }
    @Override public void send(Packet<?> packet, PacketCallbacks callbacks) {
        if (!(packet instanceof CustomPayloadS2CPacket payload) || !CHANNEL.equals(payload.getChannel())) return;
        var buf = payload.getData();
        try {
            replies.add(new Reply(buf.readUuid(), buf.isReadable() ? buf.readUuid() : null));
            context.assertTrue(!buf.isReadable(), "credit has no trailing bytes");
        } finally { buf.release(); }
    }

    private void send(Identifier id, PacketByteBuf message) {
        new CustomPayloadC2SPacket(id, message).apply(player.networkHandler);
    }

    private void connect() {
        var world = flat(context);
        var server = world.getServer();
        player = new ServerPlayerEntity(server, world, new GameProfile(UUID.randomUUID(), "paste-probe")) {
            @Override protected int getPermissionLevel() { return permission; }
        };
        server.getPlayerManager().onPlayerConnect(this, player);
        player.teleport(world, 4, 80, 4, 0, 0);
        player.setNoGravity(true);
        initial = TeleportService.position(player);
        var register = PacketByteBufs.create();
        register.writeBytes(CHANNEL.toString().getBytes(StandardCharsets.UTF_8));
        send(new Identifier("minecraft", "register"), register);
        target = CoordinateText.parse(initial.space(), "-0.125", "81.5", "4." + "12".repeat(2200));
        prepared = CompletableFuture.supplyAsync(() -> {
            String copy = CoordinateText.command(target);
            if (copy.length() <= 65536) throw new AssertionError("clipboard must exceed both limits");
            var position = CoordinateText.paste(copy, initial, 0);
            var frames = new ArrayList<HudPageTransport.Page>();
            try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(position))) {
                do { frames.add(sender.next()); } while (frames.get(frames.size() - 1).next() != null);
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
            return frames;
        }, net.minecraft.util.Util.getIoWorkerExecutor());
    }

    private void start() {
        sent = 0;
        var begin = PacketByteBufs.create();
        begin.writeByte(START);
        begin.writeUuid(prepared.join().get(0).transfer());
        send(CHANNEL, begin);
    }

    private UUID credit() {
        var reply = replies.remove();
        context.assertTrue(reply.transfer().equals(prepared.join().get(0).transfer()), "credit belongs to this upload");
        return reply.credit();
    }

    private void sendNext() {
        UUID key = credit();
        context.assertTrue(key != null, "server accepted the preceding page");
        var buf = PacketByteBufs.create();
        buf.writeByte(PAGE);
        CoordinateUpload.write(buf, key, prepared.join().get(sent++));
        send(CHANNEL, buf);
    }

    private void unchanged() {
        context.assertTrue(initial.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                "unapproved or partial uploads cannot change player authority or start travel");
    }

    void runReplay() {
        run(context, List.of(once(this::connect),
                until(() -> prepared.isDone() && ServerPlayNetworking.canSend(player, CHANNEL)),
                once(() -> {
                    context.assertTrue(prepared.join().size() > 2, "requires repeated continuation credits");
                    start();
                }),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    context.assertTrue(credit() == null, "guest receives no upload credit");
                    unchanged();
                    permission = 2;
                    start();
                }),
                until(() -> !replies.isEmpty()),
                once(this::sendNext),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    unchanged();
                    permission = 0;
                    sendNext();
                }),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    context.assertTrue(credit() == null, "permission revocation cancels a partial transfer");
                    unchanged();
                    permission = 2;
                    start();
                }),
                () -> {
                    if (replies.isEmpty()) return false;
                    if (sent == prepared.join().size()) return true;
                    unchanged();
                    sendNext();
                    return false;
                },
                once(() -> {
                    context.assertTrue(credit() == null && replies.isEmpty(), "one terminal reply for the approved upload");
                }),
                // The final credit ends the upload. Remote travel may still be parked in limbo.
                until(() -> player.getServerWorld().getRegistryKey().equals(FLAT)
                        && !engine(player.getServerWorld()).anyBusy() && !TeleportService.hasPending(player)),
                once(() -> {
                    context.assertTrue(target.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                            "the exact multi-page fractional destination survived native travel and save");
                    RebaseHarness.disconnect(player.getServer(), player);
                })));
    }
}
