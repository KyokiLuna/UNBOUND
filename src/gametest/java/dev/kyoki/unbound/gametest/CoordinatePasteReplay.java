package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import static dev.kyoki.unbound.network.CoordinatePasteNetworking.*;

import com.mojang.authlib.GameProfile;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.network.CoordinateUpload;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudNetworking;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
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
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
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
    private int permission, sent, teleportId = -1;
    private UUID view, confirmed, previous;
    private HudPageTransport.Page hudPage;
    private CompletableFuture<List<HudPageTransport.Page>> prepared;

    CoordinatePasteReplay(TestContext context) {
        super(NetworkSide.SERVERBOUND);
        this.context = context;
    }

    @Override public boolean isOpen() { return true; }
    @Override public void send(Packet<?> packet, PacketCallbacks callbacks) {
        if (packet instanceof PlayerPositionLookS2CPacket look) teleportId = look.getTeleportId();
        if (!(packet instanceof CustomPayloadS2CPacket payload)) return;
        var channel = payload.getChannel();
        if (!channel.equals(CHANNEL) && !channel.equals(LogicalHudNetworking.PAGE)
                && !channel.equals(LogicalHudNetworking.CHANNEL) && !channel.equals(LogicalHudNetworking.INVALIDATE)) return;
        var buf = payload.getData();
        try {
            if (channel.equals(LogicalHudNetworking.CHANNEL)) {
                view = HudPageTransport.Local.read(buf).origin();
            } else if (channel.equals(LogicalHudNetworking.PAGE)) {
                context.assertTrue(hudPage == null, "only one outstanding HUD credit");
                hudPage = HudPageTransport.Page.read(buf);
            } else if (channel.equals(LogicalHudNetworking.INVALIDATE)) {
                var change = HudPageTransport.Placement.read(buf);
                if (change.transfer().equals(view)) {
                    confirmed = view.equals(confirmed) ? change.resume() : null;
                    view = null;
                    hudPage = null;
                }
            } else {
                replies.add(new Reply(buf.readUuid(), buf.isReadable() ? buf.readUuid() : null));
                context.assertTrue(!buf.isReadable(), "credit has no trailing bytes");
            }
        } finally { buf.release(); }
    }

    private void send(Identifier id, PacketByteBuf message) {
        new CustomPayloadC2SPacket(id, message).apply(player.networkHandler);
    }

    private void connect(String name, double x, String destinationX) {
        var world = flat(context);
        var server = world.getServer();
        player = new ServerPlayerEntity(server, world, new GameProfile(UUID.randomUUID(), name)) {
            @Override protected int getPermissionLevel() { return permission; }
        };
        server.getPlayerManager().onPlayerConnect(this, player);
        player.teleport(world, x, 80, 4, 0, 0);
        player.setNoGravity(true);
        initial = TeleportService.position(player);
        var register = PacketByteBufs.create();
        register.writeBytes(String.join("\0", CHANNEL.toString(), LogicalHudNetworking.CHANNEL.toString(),
                LogicalHudNetworking.PAGE.toString(), LogicalHudNetworking.INVALIDATE.toString())
                .getBytes(StandardCharsets.UTF_8));
        send(new Identifier("minecraft", "register"), register);
        target = CoordinateText.parse(initial.space(), destinationX, "81.5", "4." + "12".repeat(2200));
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

    private boolean viewReady() {
        // Reply on the next test step, after the server has recorded its outstanding page.
        if (hudPage != null) {
            var page = hudPage;
            hudPage = null;
            var ack = PacketByteBufs.create();
            ack.writeUuid(page.transfer());
            ack.writeUuid(page.cursor());
            send(LogicalHudNetworking.ACK, ack);
            if (page.next() == null) confirmed = page.transfer();
        }
        return view != null && view.equals(confirmed);
    }

    private void start() { start(view); }

    private void start(UUID owner) {
        sent = 0;
        var begin = PacketByteBufs.create();
        begin.writeByte(START);
        new CoordinateUpload.Start(prepared.join().get(0).transfer(), owner).write(begin);
        send(CHANNEL, begin);
    }

    private UUID credit() {
        var reply = replies.remove();
        context.assertTrue(reply.transfer().equals(prepared.join().get(0).transfer()), "credit belongs to this upload");
        return reply.credit();
    }

    private void cancel(UUID transfer) {
        var message = PacketByteBufs.create();
        message.writeByte(CANCEL);
        message.writeUuid(transfer);
        send(CHANNEL, message);
    }

    private void cancelAfterCorrection() {
        context.assertTrue(credit() != null && replies.isEmpty(), "hold one outstanding credit");
        correct();
        // Same server turn, before END_SERVER_TICK can retire the stale upload.
        cancel(prepared.join().get(0).transfer());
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

    private void correct() {
        previous = view;
        teleportId = -1;
        player.networkHandler.requestTeleport(player.getX(), player.getY(), player.getZ(),
                player.getYaw(), player.getPitch());
        context.assertTrue(teleportId >= 0 && view == null, "same-pose correction retires the view");
        player.networkHandler.onTeleportConfirm(new TeleportConfirmC2SPacket(teleportId));
    }

    private boolean pump() {
        if (replies.isEmpty()) return false;
        if (sent == prepared.join().size()) return true;
        unchanged();
        sendNext();
        return false;
    }

    private void terminal() {
        context.assertTrue(credit() == null && replies.isEmpty(), "one terminal reply for the approved upload");
    }

    // The final credit ends the upload. Remote travel may still be parked in limbo.
    private boolean settled() {
        return player.getServerWorld().getRegistryKey().equals(FLAT)
                && !engine(player.getServerWorld()).anyBusy() && !TeleportService.hasPending(player);
    }

    private void authorize() {
        context.assertTrue(teleportId >= 0, "initial placement must be acknowledged before movement");
        player.networkHandler.onTeleportConfirm(new TeleportConfirmC2SPacket(teleportId));
        permission = 2;
    }

    private boolean ready() {
        return prepared.isDone() && ServerPlayNetworking.canSend(player, CHANNEL) && viewReady();
    }

    private void move() {
        player.networkHandler.onPlayerMove(new PlayerMoveC2SPacket.Full(player.getX() + 0.25, player.getY(),
                player.getZ(), player.getYaw(), player.getPitch(), false));
        initial = initial.offset(new PhysicalPosition(0.25, 0, 0));
        context.assertTrue(initial.equals(TeleportService.position(player)), "ordinary quarter-block step applied exactly");
    }

    /** Interleave active uploads. Only the corrected connection should lose its credit. */
    void runIsolation() {
        var peer = new CoordinatePasteReplay(context);
        run(context, List.of(once(() -> {
                    connect("paste-probe", 4, "-0.125");
                    peer.connect("paste-peer", 8, "8.875");
                    authorize();
                    peer.authorize();
                }),
                until(() -> ready() && peer.ready()),
                once(() -> {
                    context.assertTrue(!view.equals(peer.view) && prepared.join().size() > 2
                            && peer.prepared.join().size() > 2, "two independent views and multi-page uploads");
                    peer.previous = peer.view;
                    start();
                    peer.start();
                }),
                until(() -> !replies.isEmpty() && !peer.replies.isEmpty()),
                once(() -> {
                    sendNext();
                    peer.sendNext();
                }),
                until(() -> !replies.isEmpty() && !peer.replies.isEmpty()),
                once(() -> {
                    unchanged();
                    peer.unchanged();
                    peer.move();
                    correct();
                    sendNext();
                    peer.sendNext();
                }),
                until(() -> !replies.isEmpty() && !peer.replies.isEmpty() && viewReady()),
                once(() -> {
                    context.assertTrue(credit() == null && replies.isEmpty() && !view.equals(previous),
                            "only the corrected upload was retired");
                    context.assertTrue(peer.previous.equals(peer.view), "movement and another correction retain peer view");
                    unchanged();
                    peer.unchanged();
                    start();
                }),
                until(peer::pump),
                once(peer::terminal),
                until(peer::settled),
                once(() -> {
                    context.assertTrue(peer.target.equals(TeleportService.position(peer.player)), "peer kept original upload");
                    unchanged();
                }),
                until(this::pump),
                once(this::terminal),
                until(this::settled),
                once(() -> {
                    context.assertTrue(target.equals(TeleportService.position(player)) && peer.settled()
                            && peer.target.equals(TeleportService.position(peer.player))
                            && replies.isEmpty() && peer.replies.isEmpty(), "both distinct destinations survived retry");
                    RebaseHarness.disconnect(player.getServer(), player);
                    RebaseHarness.disconnect(peer.player.getServer(), peer.player);
                })));
    }

    void runReplay() {
        run(context, List.of(once(() -> connect("paste-probe", 4, "-0.125")),
                until(this::ready),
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
                until(() -> !replies.isEmpty()),
                once(this::sendNext),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    unchanged();
                    correct();
                    sendNext(); // The old credit was already in flight.
                }),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    context.assertTrue(credit() == null, "correction cancels the outstanding paste");
                    unchanged();
                }),
                until(this::viewReady),
                once(() -> {
                    context.assertTrue(!previous.equals(view), "new pose gets an independent view");
                    start(previous);
                }),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    context.assertTrue(credit() == null, "delayed START cannot adopt the new view");
                    unchanged();
                    start();
                }),
                until(() -> !replies.isEmpty()),
                once(this::cancelAfterCorrection),
                until(this::viewReady),
                once(() -> {
                    unchanged();
                    context.assertTrue(replies.size() == 1 && credit() == null,
                            "client CANCEL before the tick must not swallow the correction rejection");
                    start();
                }),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    context.assertTrue(credit() != null && replies.isEmpty(), "hold credit across tick");
                    correct();
                }),
                until(() -> viewReady() && !replies.isEmpty()),
                once(() -> {
                    cancel(prepared.join().get(0).transfer());
                    context.assertTrue(replies.size() == 1 && credit() == null,
                            "late CANCEL must not duplicate the tick rejection");
                    unchanged();
                    start();
                }),
                until(() -> !replies.isEmpty()),
                once(() -> {
                    context.assertTrue(credit() != null, "retry earned a fresh credit");
                    cancel(prepared.join().get(0).transfer());
                    context.assertTrue(replies.isEmpty(), "ordinary cancellation remains silent");
                    unchanged();
                    start();
                    cancel(UUID.randomUUID()); // A different transfer cannot retire this retry.
                }),
                until(this::pump),
                once(this::terminal),
                until(this::settled),
                once(() -> {
                    context.assertTrue(target.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                            "the exact multi-page fractional destination survived native travel and save");
                    RebaseHarness.disconnect(player.getServer(), player);
                })));
    }
}
