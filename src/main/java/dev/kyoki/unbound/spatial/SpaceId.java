package dev.kyoki.unbound.spatial;

import java.util.Objects;
import java.util.regex.Pattern;

/** Dimension identifiers are data, including modded dimensions. */
public record SpaceId(String value) {
    private static final Pattern NAMESPACED = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    public SpaceId {
        Objects.requireNonNull(value, "space");
        if (!NAMESPACED.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid namespaced space: " + value);
        }
    }
    @Override public String toString() { return value; }
}
