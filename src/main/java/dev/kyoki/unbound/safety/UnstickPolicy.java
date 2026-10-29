package dev.kyoki.unbound.safety;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Cooldown rule for {@code /unbound unstick}. Pure Java (no Minecraft types) so it is unit-testable.
 *
 * <p>The clock is the server tick counter. If the clock ever moves backwards (server restart, world swap)
 * the recorded use is stale and the player is allowed, so nobody can be locked out of their escape hatch.
 */
public final class UnstickPolicy {
    /** 30 seconds at 20 ticks per second. */
    public static final long COOLDOWN_TICKS = 600L;

    /** Outcome of {@link #tryUse}. {@code remainingTicks} is 0 when allowed. */
    public record Result(boolean allowed, long remainingTicks) {}

    private final Map<UUID, Long> lastUse = new HashMap<>();
    private final long cooldownTicks;

    public UnstickPolicy() {
        this(COOLDOWN_TICKS);
    }

    public UnstickPolicy(long cooldownTicks) {
        if (cooldownTicks < 0) throw new IllegalArgumentException("cooldownTicks < 0");
        this.cooldownTicks = cooldownTicks;
    }

    /** Records a use and returns allowed, or returns the remaining cooldown without recording. */
    public synchronized Result tryUse(UUID player, long nowTick) {
        Long last = lastUse.get(player);
        if (last != null && nowTick >= last) {
            long elapsed = nowTick - last;
            if (elapsed < cooldownTicks) {
                return new Result(false, cooldownTicks - elapsed);
            }
        }
        lastUse.put(player, nowTick);
        return new Result(true, 0L);
    }

    public synchronized void clear() {
        lastUse.clear();
    }

    /** Whole seconds, rounded up, for player-facing messages. */
    public static long secondsCeil(long ticks) {
        return (ticks + 19L) / 20L;
    }
}
