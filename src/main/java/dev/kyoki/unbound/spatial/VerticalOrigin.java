package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

/**
 * Vertical frame: a sector index. Physical Y is the logical Y minus {@code sector * Y_SECTOR_BLOCKS}.
 * Arithmetic only; wiring into dimension height/min_y is Phase 3c (see PLAN.md).
 * The physical window is [-Y_SECTOR_BLOCKS, Y_SECTOR_BLOCKS), which contains vanilla's maximum
 * dimension height window [-2032, 2032) (LIMITS.md, max-dimension-height) and is far inside the +-20M world rule.
 */
public record VerticalOrigin(ExactInteger sector) {
    private static final ExactInteger SIZE = ExactInteger.of(FrameConstants.Y_SECTOR_BLOCKS);
    public static final int WINDOW_BLOCKS = FrameConstants.Y_SECTOR_BLOCKS;

    public VerticalOrigin(BigInteger sector) { this(ExactInteger.of(sector)); }
    public VerticalOrigin { Objects.requireNonNull(sector, "sector"); }
    public static VerticalOrigin zero() { return new VerticalOrigin(ExactInteger.ZERO); }

    public LogicalVerticalAxis toLogical(double physicalY) {
        if (!Double.isFinite(physicalY) || physicalY < -WINDOW_BLOCKS || physicalY >= WINDOW_BLOCKS) {
            throw new IllegalArgumentException("Physical Y outside the vertical window");
        }
        long floor = (long) Math.floor(physicalY); // UNBOUND-ALLOW: physical input, range-checked above
        return LogicalVerticalAxis.ofBlock(sector.multiply(SIZE).add(ExactInteger.of(floor)),
                ExactDecimal.of(physicalY).subtract(ExactDecimal.of(ExactInteger.of(floor))));
    }

    public double toPhysical(LogicalVerticalAxis logical) {
        Objects.requireNonNull(logical, "logical");
        ExactInteger delta = logical.absoluteBlock().subtract(sector.multiply(SIZE));
        if (delta.compareTo(ExactInteger.of(-WINDOW_BLOCKS)) < 0 || delta.compareTo(ExactInteger.of(WINDOW_BLOCKS)) >= 0) {
            throw new IllegalArgumentException("Logical Y is outside this vertical window");
        }
        return ExactDecimal.of(delta).add(logical.fraction()).doubleValue(); // UNBOUND-ALLOW: range-checked to +-window
    }

    public VerticalOrigin shifted(int blockDelta) {
        if (blockDelta % FrameConstants.Y_SECTOR_BLOCKS != 0) throw new IllegalArgumentException("Vertical shift must be sector-aligned");
        return new VerticalOrigin(sector.add(ExactInteger.of(blockDelta / FrameConstants.Y_SECTOR_BLOCKS)));
    }

    /** Displacement (a multiple of the vertical sector) that re-centers {@code physicalY}, if it crossed the threshold. */
    public static Optional<Integer> rebaseDisplacement(double physicalY) {
        if (!Double.isFinite(physicalY)) throw new IllegalArgumentException("Nonfinite Y");
        if (Math.abs(physicalY) < FrameConstants.Y_REBASE_THRESHOLD_BLOCKS) return Optional.empty();
        long d = Math.round(physicalY / FrameConstants.Y_SECTOR_BLOCKS) * (long) FrameConstants.Y_SECTOR_BLOCKS;
        return Optional.of(Math.toIntExact(d));
    }
}
