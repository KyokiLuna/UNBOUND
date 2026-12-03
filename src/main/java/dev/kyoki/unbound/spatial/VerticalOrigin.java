package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

/**
 * Vertical frame: an exact 2,048-block sector and a bounded 256-block page offset.
 * Logical axis codecs retain their original sector units; only the physical frame moves by pages.
 * The physical window is [-Y_SECTOR_BLOCKS, Y_SECTOR_BLOCKS), which contains vanilla's maximum
 * dimension height window [-2032, 2032) (LIMITS.md, max-dimension-height) and is far inside the +-20M world rule.
 */
public record VerticalOrigin(ExactInteger sector, int pageOffset) {
    private static final ExactInteger SIZE = ExactInteger.of(FrameConstants.Y_SECTOR_BLOCKS);
    public static final int PAGE_BLOCKS = 256;
    public static final int PAGES_PER_SECTOR = FrameConstants.Y_SECTOR_BLOCKS / PAGE_BLOCKS;
    public static final int WINDOW_BLOCKS = FrameConstants.Y_SECTOR_BLOCKS;

    public VerticalOrigin(ExactInteger sector) { this(sector, 0); }
    public VerticalOrigin(BigInteger sector) { this(ExactInteger.of(sector), 0); }
    public VerticalOrigin(BigInteger sector, int pageOffset) { this(ExactInteger.of(sector), pageOffset); }
    public VerticalOrigin {
        Objects.requireNonNull(sector, "sector");
        sector = sector.add(ExactInteger.of(Math.floorDiv(pageOffset, PAGES_PER_SECTOR)));
        pageOffset = Math.floorMod(pageOffset, PAGES_PER_SECTOR);
    }
    public static VerticalOrigin zero() { return new VerticalOrigin(ExactInteger.ZERO); }

    /** Exact logical block at physical Y zero. No logical coordinate is narrowed. */
    public ExactInteger originBlock() {
        return sector.multiply(SIZE).add(ExactInteger.of(pageOffset * PAGE_BLOCKS));
    }

    public LogicalVerticalAxis toLogical(double physicalY) {
        if (!Double.isFinite(physicalY) || physicalY < -WINDOW_BLOCKS || physicalY >= WINDOW_BLOCKS) {
            throw new IllegalArgumentException("Physical Y outside the vertical window");
        }
        int floor = (int) Math.floor(physicalY); // UNBOUND-ALLOW: physical input, range-checked above
        int offset = pageOffset * PAGE_BLOCKS + floor;
        var containing = sector.add(ExactInteger.of(Math.floorDiv(offset, WINDOW_BLOCKS)));
        return new LogicalVerticalAxis(containing, Math.floorMod(offset, WINDOW_BLOCKS),
                ExactDecimal.of(physicalY).subtract(ExactDecimal.of(ExactInteger.of(floor))));
    }

    public double toPhysical(LogicalVerticalAxis logical) {
        int block = localBlock(logical);
        double value = ExactDecimal.of(block).add(logical.fraction()).doubleValue(); // UNBOUND-ALLOW: bounded physical projection
        return Math.floor(value) > block ? Math.nextDown(value) : value;
    }

    int localBlock(LogicalVerticalAxis logical) {
        Objects.requireNonNull(logical, "logical");
        final int sectorDelta;
        try { sectorDelta = logical.sector().boundedDifference(sector, -1, 1); }
        catch (ArithmeticException outside) { throw new IllegalArgumentException("Logical Y is outside this vertical window", outside); }
        int delta = sectorDelta * WINDOW_BLOCKS + logical.block() - pageOffset * PAGE_BLOCKS;
        if (delta < -WINDOW_BLOCKS || delta >= WINDOW_BLOCKS) {
            throw new IllegalArgumentException("Logical Y is outside this vertical window");
        }
        return delta;
    }

    public VerticalOrigin shifted(int blockDelta) {
        if (blockDelta % FrameConstants.Y_SECTOR_BLOCKS != 0) throw new IllegalArgumentException("Vertical shift must be sector-aligned");
        return new VerticalOrigin(sector.add(ExactInteger.of(blockDelta / FrameConstants.Y_SECTOR_BLOCKS)), pageOffset);
    }

    public VerticalOrigin shiftedPages(int pages) { return shiftedPages(ExactInteger.of(pages)); }

    /** Exact page arithmetic also permits selecting a remote frame without materializing a huge index. */
    public VerticalOrigin shiftedPages(ExactInteger pages) {
        var split = GridMath.split(Objects.requireNonNull(pages, "pages"), PAGES_PER_SECTOR);
        return new VerticalOrigin(sector.add(split.index()), pageOffset + split.offset());
    }

    /** Displacement (a multiple of the vertical sector) that re-centers {@code physicalY}, if it crossed the threshold. */
    public static Optional<Integer> rebaseDisplacement(double physicalY) {
        if (!Double.isFinite(physicalY)) throw new IllegalArgumentException("Nonfinite Y");
        if (Math.abs(physicalY) < FrameConstants.Y_REBASE_THRESHOLD_BLOCKS) return Optional.empty();
        long d = Math.round(physicalY / FrameConstants.Y_SECTOR_BLOCKS) * (long) FrameConstants.Y_SECTOR_BLOCKS;
        return Optional.of(Math.toIntExact(d));
    }
}
