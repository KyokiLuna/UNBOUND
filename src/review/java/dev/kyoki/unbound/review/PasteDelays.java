package dev.kyoki.unbound.review;

import dev.kyoki.unbound.network.CoordinatePasteNetworking;
import dev.kyoki.unbound.network.CoordinateUpload;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;

/** One deliberate delay at a time, on the isolated client's integrated server only. */
public final class PasteDelays {
    enum Step { START, CREDIT, DECODE }
    private static volatile PasteDelays active;
    private final GameplayPosition destination;
    final Step step;
    final UUID view;
    private UUID transfer;
    private int credits, pages, completions;
    private Runnable pending;
    private boolean released, violated;

    PasteDelays(Step step, UUID view, GameplayPosition destination) {
        if (active != null || view == null) throw new IllegalStateException("No free paste delay");
        this.step = step;
        this.view = view;
        this.destination = destination;
        active = this;
    }

    /** Install after all mods initialize and before the first local connection copies the receivers. */
    static void install() {
        var channel = CoordinatePasteNetworking.CHANNEL;
        var serverReceiver = ServerPlayNetworking.unregisterGlobalReceiver(channel);
        var clientReceiver = ClientPlayNetworking.unregisterGlobalReceiver(channel);
        if (serverReceiver == null || clientReceiver == null)
            throw new IllegalStateException("Missing production paste receivers");
        if (!ServerPlayNetworking.registerGlobalReceiver(channel, (server, player, handler, buf, sender) -> {
            var delay = active;
            if (delay == null || !delay.request(buf, copy -> serverReceiver.receive(server, player, handler, copy, sender)))
                serverReceiver.receive(server, player, handler, buf, sender);
        })) throw new IllegalStateException("Cannot observe paste requests");
        if (!ClientPlayNetworking.registerGlobalReceiver(channel, (client, handler, buf, sender) -> {
            var delay = active;
            if (delay == null || !delay.reply(buf, copy -> clientReceiver.receive(client, handler, copy, sender)))
                clientReceiver.receive(client, handler, buf, sender);
        })) throw new IllegalStateException("Cannot observe paste credits");
    }

    // The networking layer owns buf. Copy just one bounded control message, never a whole upload.
    private void hold(PacketByteBuf buf, Consumer<PacketByteBuf> delivery) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        pending = () -> {
            var copy = PacketByteBufs.create();
            try {
                copy.writeBytes(bytes);
                delivery.accept(copy);
            } finally { copy.release(); }
        };
    }

    private static UUID id(PacketByteBuf buf, int offset) {
        int i = buf.readerIndex() + offset;
        return new UUID(buf.getLong(i), buf.getLong(i + 8));
    }

    private synchronized boolean request(PacketByteBuf buf, Consumer<PacketByteBuf> delivery) {
        int op = buf.getUnsignedByte(buf.readerIndex());
        if (op == CoordinatePasteNetworking.START && buf.readableBytes() == 33 && view.equals(id(buf, 17))) {
            if (transfer != null) { violated = true; return false; }
            transfer = id(buf, 1);
            if (step == Step.START) { hold(buf, delivery); return true; }
        }
        if (op == CoordinatePasteNetworking.PAGE && buf.readableBytes() >= 33 && id(buf, 17).equals(transfer)) {
            pages++;
            if (released || step != Step.DECODE) violated = true;
        }
        return false;
    }

    private synchronized boolean reply(PacketByteBuf buf, Consumer<PacketByteBuf> delivery) {
        if (buf.readableBytes() < 16 || !id(buf, 0).equals(transfer)) return false;
        if (buf.readableBytes() == 16) {
            completions++;
            if (step != Step.CREDIT && !released) violated = true;
        } else {
            credits++;
            if (released || step == Step.START || buf.readableBytes() != 32) violated = true;
            if (step == Step.CREDIT && credits == 1) { hold(buf, delivery); return true; }
        }
        return false;
    }

    /** Invoked by the diagnostic mixin only. Capture the actual final decoded callback on the server. */
    public static BiConsumer<Optional<GameplayPosition>, Throwable> intercept(CoordinateUpload.Frame frame,
            BiConsumer<Optional<GameplayPosition>, Throwable> deliver) {
        var delay = active;
        if (delay == null || delay.step != Step.DECODE || frame.page().next() != null) return deliver;
        return (point, failure) -> {
            synchronized (delay) {
                if (delay == active && frame.page().transfer().equals(delay.transfer)
                        && failure == null && point.equals(Optional.of(delay.destination)) && delay.pending == null) {
                    delay.pending = () -> deliver.accept(point, null);
                    return;
                }
            }
            deliver.accept(point, failure);
        };
    }

    synchronized boolean ready() {
        if (violated || completions != 0) throw new IllegalStateException("Premature completion at " + step);
        return pending != null;
    }

    void release() {
        Runnable delivery;
        synchronized (this) {
            if (pending == null || released) throw new IllegalStateException("No delayed " + step);
            released = true;
            delivery = pending;
            pending = null;
        }
        delivery.run();
    }

    synchronized boolean finished() {
        if (violated || completions > 1) throw new IllegalStateException("Unexpected paste traffic at " + step);
        if (!released || completions == 0) return false;
        boolean valid = switch (step) {
            case START -> credits == 0 && pages == 0;
            case CREDIT -> credits == 1 && pages == 0;
            case DECODE -> pages > 2 && credits == pages;
        };
        if (!valid) throw new IllegalStateException("Unexpected " + step + " credits=" + credits + " pages=" + pages);
        active = null;
        return true;
    }

    static void clear() { active = null; }
}
