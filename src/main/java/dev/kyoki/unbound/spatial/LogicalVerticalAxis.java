package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.util.Objects;

/** Exact paged sector, checked local block and retained exact fractional authority. */
public record LogicalVerticalAxis(ExactInteger sector, int block, ExactDecimal fraction) {
    public static final int SECTOR_BLOCKS = FrameConstants.Y_SECTOR_BLOCKS;
    private static final ExactInteger SIZE = ExactInteger.of(SECTOR_BLOCKS);

    public LogicalVerticalAxis {
        Objects.requireNonNull(sector, "sector");
        if (block < 0 || block >= SECTOR_BLOCKS) throw new IllegalArgumentException("Noncanonical block");
        Objects.requireNonNull(fraction, "fraction");
        if (fraction.signum() < 0 || fraction.compareTo(ExactDecimal.ONE) >= 0)
            throw new IllegalArgumentException("Fraction must be in [0, 1)");
        fraction = fraction.stripTrailingZeros();
    }
    public LogicalVerticalAxis(BigInteger sector,int block,ExactDecimal fraction) { this(ExactInteger.of(sector),block,fraction); }
    public LogicalVerticalAxis(BigInteger sector,int block,BigDecimal fraction) { this(ExactInteger.of(sector),block,ExactDecimal.of(fraction)); }
    public LogicalVerticalAxis(ExactInteger sector,int block,BigDecimal fraction) { this(sector,block,ExactDecimal.of(fraction)); }
    public LogicalVerticalAxis(BigInteger sector,int block,double fraction) { this(ExactInteger.of(sector),block,ExactDecimal.of(fraction)); }
    public LogicalVerticalAxis(ExactInteger sector,int block,double fraction) { this(sector,block,ExactDecimal.of(fraction)); }
    public static LogicalVerticalAxis ofBlock(BigInteger block,BigDecimal fraction) { return ofBlock(ExactInteger.of(block),ExactDecimal.of(fraction)); }
    public static LogicalVerticalAxis ofBlock(BigInteger block,ExactDecimal fraction) { return ofBlock(ExactInteger.of(block),fraction); }
    public static LogicalVerticalAxis ofBlock(ExactInteger block,BigDecimal fraction) { return ofBlock(block,ExactDecimal.of(fraction)); }
    public static LogicalVerticalAxis ofBlock(BigInteger block,double fraction) { return ofBlock(ExactInteger.of(block),ExactDecimal.of(fraction)); }
    public static LogicalVerticalAxis ofBlock(ExactInteger block,double fraction) { return ofBlock(block,ExactDecimal.of(fraction)); }
    public static LogicalVerticalAxis ofBlock(ExactInteger absoluteBlock,ExactDecimal fraction) {
        GridMath.ExactCell cell=GridMath.split(absoluteBlock,SECTOR_BLOCKS);
        return new LogicalVerticalAxis(cell.index(),cell.offset(),fraction);
    }
    public ExactInteger absoluteBlock() { return sector.multiply(SIZE).add(ExactInteger.of(block)); }
    public LogicalVerticalAxis addBlocks(ExactInteger delta) { return ofBlock(absoluteBlock().add(delta),fraction); }
    public LogicalVerticalAxis addBlocks(BigInteger delta) { return addBlocks(ExactInteger.of(delta)); }
    public String exactDisplay() { return ExactDecimal.of(absoluteBlock()).add(fraction).summary(256); }
}
