package dev.kyoki.unbound.client;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.network.HudPageReceiverWorker;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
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

    ClientHud(HudPageReceiverWorker pages, Executor client) {
        this.pages = pages;
        this.client = client;
    }

    void local(H handler, HudPageTransport.Local received) {
        if (owner != handler || local == null || !received.origin().equals(local.origin())) {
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

    GameplayPosition frame() { return frame; }

    boolean disconnect(H handler) {
        if (owner != handler) return false;
        owner = null;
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
