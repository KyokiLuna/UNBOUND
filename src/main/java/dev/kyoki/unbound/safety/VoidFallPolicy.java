package dev.kyoki.unbound.safety;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One recall offer per uninterrupted empty-space fall. Server ticks, not wall time. */
public final class VoidFallPolicy {
    public static final int DEFAULT_FALL_TICKS = 15 * 20;
    private record Fall(long began, long last, boolean offered) { }
    private final Map<UUID, Fall> falls = new HashMap<>();
    private final int delay;
    public VoidFallPolicy() { this(DEFAULT_FALL_TICKS); }
    public VoidFallPolicy(int delay) {
        if (delay <= 0) throw new IllegalArgumentException("Recall delay must be positive");
        this.delay = delay;
    }
    public boolean observe(UUID id, long now, boolean fallingThroughAir) {
        if (!fallingThroughAir) { falls.remove(id); return false; }
        Fall old = falls.get(id);
        if (old == null || now < old.last) old = new Fall(now, now, false);
        boolean offer = !old.offered && now - old.began >= delay;
        falls.put(id, new Fall(old.began, now, old.offered || offer));
        return offer;
    }
    public boolean offered(UUID id) { Fall fall=falls.get(id); return fall!=null && fall.offered; }
    public void forget(UUID id) { falls.remove(id); }
    public void clear() { falls.clear(); }
}
