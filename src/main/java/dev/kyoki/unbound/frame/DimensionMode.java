package dev.kyoki.unbound.frame;

import java.util.UUID;
import net.minecraft.util.Identifier;

/** Client-thread ownership, scoped to one ClientWorld, including a same-key reconnect. */
public final class DimensionMode {
    public interface View { DimensionMode unbound$mode(); }

    private UUID pending;
    private Boolean logical;

    public UUID request() {
        if (pending != null || logical != null) return null;
        pending = UUID.randomUUID();
        return pending;
    }

    public boolean accept(UUID token, Identifier expected, Identifier actual, boolean enrolled) {
        if (pending == null || !pending.equals(token) || !expected.equals(actual)) return false;
        pending = null;
        logical = enrolled;
        return true;
    }

    public boolean logical() { return Boolean.TRUE.equals(logical); }

    public boolean blockNativeCopy(boolean advertised) {
        return logical == null ? advertised || pending != null : logical;
    }
}
