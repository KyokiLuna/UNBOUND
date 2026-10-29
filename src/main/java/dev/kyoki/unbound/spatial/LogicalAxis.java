package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.util.Objects;

/** Canonical sector + local block + fraction. Never convert the absolute axis to double. */
public record LogicalAxis(BigInteger sector, int block, BigDecimal fraction) {
    public static final int SECTOR_BLOCKS = FrameConstants.SECTOR_BLOCKS;
    private static final BigInteger SIZE = BigInteger.valueOf(SECTOR_BLOCKS);

    public LogicalAxis {
        Objects.requireNonNull(sector, "sector");
        if (block < 0 || block >= SECTOR_BLOCKS) throw new IllegalArgumentException("Noncanonical block");
        Objects.requireNonNull(fraction, "fraction");
        if (fraction.signum() < 0 || fraction.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Fraction must be in [0, 1)");
        }
        fraction = fraction.stripTrailingZeros();
    }

    public LogicalAxis(BigInteger sector, int block, double fraction) {
        this(sector, block, exactFraction(fraction));
    }

    public static LogicalAxis ofBlock(BigInteger absoluteBlock, double fraction) {
        return ofBlock(absoluteBlock, exactFraction(fraction));
    }

    private static BigDecimal exactFraction(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite fraction");
        return new BigDecimal(value);
    }

    public static LogicalAxis ofBlock(BigInteger absoluteBlock, BigDecimal fraction) {
        Objects.requireNonNull(absoluteBlock, "absoluteBlock");
        GridMath.Cell cell = GridMath.split(absoluteBlock, SECTOR_BLOCKS);
        return new LogicalAxis(cell.index(), cell.offset(), fraction);
    }

    public BigInteger absoluteBlock() { return sector.multiply(SIZE).add(BigInteger.valueOf(block)); }
    public LogicalAxis addBlocks(BigInteger delta) { return ofBlock(absoluteBlock().add(delta), fraction); }
    public String exactDisplay() { return absoluteBlock() + " + " + fraction; }
}
