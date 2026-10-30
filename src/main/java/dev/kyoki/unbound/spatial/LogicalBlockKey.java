package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Stable block identity; the Y field remains bounded for the horizontal milestone. */
public record LogicalBlockKey(SpaceId space, ExactInteger x, int y, ExactInteger z) {
    public LogicalBlockKey(SpaceId space,BigInteger x,int y,BigInteger z) { this(space,ExactInteger.of(x),y,ExactInteger.of(z)); }
    public LogicalBlockKey {
        Objects.requireNonNull(space, "space"); Objects.requireNonNull(x, "x"); Objects.requireNonNull(z, "z");
    }
}
