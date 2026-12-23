package dev.kyoki.unbound.client;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.network.HudPageReceiverWorker;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Client-thread state. A page may complete after a newer origin, movement or connection. */
final class ClientHud<H> {
    private final HudPageReceiverWorker pages;
    private final Executor client;
    private H owner;
    private HudPageTransport.Local local;
    private LogicalHudPacket origin;
    private GameplayPosition frame;
    private LogicalHudPacket position;
    private record Retained(UUID token, GameplayPosition origin, GameplayPosition frame) { }
    private Retained retained;

    ClientHud(HudPageReceiverWorker pages, Executor client) {
        this.pages = pages;
        this.client = client;
    }

    void local(H handler, HudPageTransport.Local received) {
        var pending = retained;
        retained = null;
        if (pending != null && handler == owner && pending.token().equals(received.origin())) {
            // Never revive old identity-based clipboard, inspection or confirmation callbacks.
            origin = new LogicalHudPacket(pending.origin());
            var previous = pending.frame();
            frame = new GameplayPosition(previous.space(), previous.x(), previous.y(), previous.z());
        } else if (owner != handler || local == null || !received.origin().equals(local.origin())) {
            if (local != null && origin == null) resetPages();
            owner = handler;
            origin = null;
            frame = null;
            position = null;
        }
        local = received;
        update();
    }

    private boolean expects(H handler, HudPageTransport.Page page) {
        return handler == owner && local != null && origin == null && local.origin().equals(page.transfer());
    }

    void page(H handler, HudPageTransport.Page page, Supplier<H> active, Runnable acknowledge) {
        if (active.get() != handler || !expects(handler, page)) return;
        pages.accept(page).whenCompleteAsync((value, failure) -> {
            if (active.get() != handler || !expects(handler, page)) return;
            if (failure != null) {
                Unbound.LOGGER.error("Logical HUD continuation failed", failure);
                return;
            }
            if (value.isPresent()) {
                origin = value.get();
                frame = origin.frameOrigin();
                update();
            }
            acknowledge.run();
        }, client);
    }

    private void update() {
        if (origin != null) position = new LogicalHudPacket(origin.position().offset(
                new PhysicalPosition(local.x(), local.y(), local.z())));
    }

    LogicalHudPacket position() { return position; }

    LogicalHudPacket origin(H handler, String space) {
        return handler == owner && origin != null && origin.position().space().value().equals(space) ? origin : null;
    }

    UUID view(H handler, String space) {
        return origin(handler, space) == null ? null : local.origin();
    }

    GameplayPosition frame() { return frame; }

    /** Retire exactly the placement being replaced. A late message must not clear a later transfer. */
    boolean invalidate(H handler, HudPageTransport.Placement change) {
        if (handler != owner) return false;
        if (retained != null) return retained.token().equals(change.transfer()) && disconnect(handler);
        if (local == null || !local.origin().equals(change.transfer())) return false;
        if (change.resume() == null || origin == null) return disconnect(handler);
        retained = new Retained(change.resume(), origin.position(), frame);
        origin = null;
        frame = null;
        position = null;
        local = null;
        return true;
    }

    boolean disconnect(H handler) {
        if (owner != handler) return false;
        owner = null;
        retained = null;
        origin = null;
        frame = null;
        local = null;
        position = null;
        resetPages();
        return true;
    }

    private void resetPages() {
        pages.reset().exceptionally(failure -> {
            Unbound.LOGGER.warn("Could not remove temporary logical HUD pages", failure);
            return null;
        });
    }
}
