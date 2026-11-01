package dev.kyoki.unbound.spatial;

/** A logical horizontal plane viewed by bounded native sea-relative predicates. */
public final class SeaLevelProjection {
    // Native World callers use offsets from -33 (GlowSquid) through +10 (dragon).
    // One additional block preserves strict and inclusive comparisons at either window edge.
    private static final int MARGIN = 34;
    private SeaLevelProjection() { }

    public static int project(VerticalOrigin origin, int logicalSeaLevel, int bottom, int top) {
        if (bottom >= top) throw new IllegalArgumentException("Empty sea-level view");
        int lower = Math.subtractExact(bottom, MARGIN), upper = Math.addExact(top, MARGIN);
        var local = ExactInteger.of(logicalSeaLevel).subtract(origin.originBlock());
        // Compare exact axes before narrowing: only the checked current-chart representative enters vanilla.
        return local.max(ExactInteger.of(lower)).min(ExactInteger.of(upper)).intValueExact();
    }

    public static boolean atOrAbove(VerticalOrigin origin, int logicalSeaLevel, int physicalY) {
        return ExactInteger.of(logicalSeaLevel).compareTo(origin.originBlock().add(ExactInteger.of(physicalY))) >= 0;
    }
}
