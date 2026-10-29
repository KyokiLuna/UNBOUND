package dev.kyoki.unbound.spatial;

import java.util.Objects;

public record LogicalPosition(SpaceId space, LogicalAxis x, double y, LogicalAxis z) {
    public LogicalPosition {
        Objects.requireNonNull(space, "space");
        Objects.requireNonNull(x, "x");
        Objects.requireNonNull(z, "z");
        if (!Double.isFinite(y)) throw new IllegalArgumentException("Nonfinite Y");
        if (y == 0) y = 0;
    }
}
