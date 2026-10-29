package dev.kyoki.unbound.spatial;

import java.util.Objects;

/** Dimension identifiers are data, including modded dimensions. */
public record SpaceId(String value) {
    public SpaceId {
        Objects.requireNonNull(value, "space");
        if (!value.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) {
            throw new IllegalArgumentException("Invalid namespaced space: " + value);
        }
    }
    @Override public String toString() { return value; }
}
