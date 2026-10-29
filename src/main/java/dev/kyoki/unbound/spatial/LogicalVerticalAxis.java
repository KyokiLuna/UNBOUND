package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * Canonical vertical sector + local block + exact fraction. Same exactness contract as {@link LogicalAxis},
 * with its own (much smaller) sector, {@link FrameConstants#Y_SECTOR_BLOCKS}: vanilla dimension height is at
 * most 4064, so the vertical frame must rebase far more tightly than the horizontal one (provisional, D6).
 */
public record LogicalVerticalAxis(BigInteger sector, int block, BigDecimal fraction) {
    public static final int SECTOR_BLOCKS = FrameConstants.Y_SECTOR_BLOCKS;
    private static final BigInteger SIZE = BigInteger.valueOf(SECTOR_BLOCKS);

    public LogicalVerticalAxis {
        Objects.requireNonNull(sector, "sector");
        if (block < 0 || block >= SECTOR_BLOCKS) throw new IllegalArgumentException("Noncanonical block");
        Objects.requireNonNull(fraction, "fraction");
        if (fraction.signum() < 0 || fraction.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Fraction must be in [0, 1)");
        }
        fraction = fraction.stripTrailingZeros();
    }

    public static LogicalVerticalAxis ofBlock(BigInteger absoluteBlock, BigDecimal fraction) {
        Objects.requireNonNull(absoluteBlock, "absoluteBlock");
        GridMath.Cell cell = GridMath.split(absoluteBlock, SECTOR_BLOCKS);
        return new LogicalVerticalAxis(cell.index(), cell.offset(), fraction);
    }

    public static LogicalVerticalAxis ofBlock(BigInteger absoluteBlock, double fraction) {
        if (!Double.isFinite(fraction)) throw new IllegalArgumentException("Nonfinite fraction");
        return ofBlock(absoluteBlock, new BigDecimal(fraction));
    }

    public BigInteger absoluteBlock() { return sector.multiply(SIZE).add(BigInteger.valueOf(block)); }
    public LogicalVerticalAxis addBlocks(BigInteger delta) { return ofBlock(absoluteBlock().add(delta), fraction); }
    public String exactDisplay() { return absoluteBlock() + " + " + fraction; }
}
