package dev.kyoki.unbound.spatial;

import java.util.Optional;
import java.util.OptionalInt;

/** The native debug gallery occupies a finite rectangle at the exact logical origin. */
public final class DebugGalleryAddress {
    private DebugGalleryAddress() { }
    public record Column(int x, int z) { }

    public static Optional<Column> column(SimulationOrigin origin, int physicalX, int physicalZ, int nativeMaximum) {
        if (nativeMaximum <= 0) throw new IllegalArgumentException("Empty native gallery");
        var logical = origin.blockKey(physicalX, 0, physicalZ);
        var maximum = ExactInteger.of(nativeMaximum);
        if (logical.x().signum() <= 0 || logical.z().signum() <= 0
                || logical.x().compareTo(maximum) > 0 || logical.z().compareTo(maximum) > 0) return Optional.empty();
        return Optional.of(new Column(logical.x().intValueExact(), logical.z().intValueExact()));
    }

    /** Paired endpoints distinguish a row at the bottom boundary from a distant clamped row. */
    public static OptionalInt row(ExactInteger ySector, int logicalY, int bottom, int top) {
        return row(new VerticalOrigin(ySector), logicalY, bottom, top);
    }

    public static OptionalInt row(VerticalOrigin origin, int logicalY, int bottom, int top) {
        int first = GenerationProjection.physicalYClamped(origin, logicalY, bottom, top);
        int end = GenerationProjection.physicalYClamped(origin, Math.addExact(logicalY, 1), bottom, top);
        return end > first ? OptionalInt.of(first) : OptionalInt.empty();
    }
}
