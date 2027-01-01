package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Shared floor division for grids. Java/BigInteger truncation is wrong for negative cells. */
public final class GridMath {
    private GridMath() { }
    public static Cell split(BigInteger coordinate, int size) {
        Objects.requireNonNull(coordinate, "coordinate");
        if (size <= 0) throw new IllegalArgumentException("Nonpositive grid size");
        BigInteger divisor = BigInteger.valueOf(size);
        BigInteger[] parts = coordinate.divideAndRemainder(divisor);
        if (parts[1].signum() < 0) {
            parts[0] = parts[0].subtract(BigInteger.ONE);
            parts[1] = parts[1].add(divisor);
        }
        return new Cell(parts[0], parts[1].intValueExact());
    }
    public static ExactCell split(ExactInteger coordinate, int size) {
        Objects.requireNonNull(coordinate, "coordinate");
        if (size <= 0) throw new IllegalArgumentException("Nonpositive grid size");
        if (coordinate.isDense() && (size & (size - 1)) == 0) {
            // Arithmetic shift gives the floor even at negative boundaries.
            // The low bits are exactly the nonnegative offset in that cell.
            var dense = coordinate.toBigIntegerExact();
            int mask = size - 1;
            int offset = dense.bitLength() < Integer.SIZE ? dense.intValueExact() & mask
                    : dense.and(BigInteger.valueOf(mask)).intValueExact();
            var index = dense.shiftRight(Integer.numberOfTrailingZeros(size));
            return new ExactCell(ExactInteger.of(index), offset);
        }
        ExactInteger[] parts = coordinate.floorDivRem(size);
        return new ExactCell(parts[0], parts[1].intValueExact());
    }
    public record ExactCell(ExactInteger index, int offset) { }
    /** Bounded grid offset in a concrete address or within a named chart's exact local coordinates. */
    public static int floorOffset(ExactInteger coordinate, int size) {
        return Objects.requireNonNull(coordinate, "coordinate").chartOffset().floorRemainder(size);
    }
    /** The numerical block and sub-block residual relative to a cell boundary.
     * Excludes the absolute owner. Stored legacy frames still use split and floorOffset. */
    public static Phase numericalPhase(ExactInteger coordinate, int width) {
        if (width <= 0) throw new IllegalArgumentException("Nonpositive grid size");
        return Objects.requireNonNull(coordinate, "coordinate").numericalPhase(width);
    }

    /** Include the axis residual in an explicit alignment query. A scaled legacy
     * anchor can already contain a fractional block. This cannot select a saved owner. */
    public static Phase numericalPhase(ExactInteger coordinate, ExactDecimal residual, int width) {
        if (residual.floor().signum() != 0) throw new IllegalArgumentException("Expected fraction in [0, 1)");
        var anchor = numericalPhase(coordinate, width);
        if (residual.signum() == 0) return anchor;
        if (anchor.fraction().signum() == 0) return new Phase(anchor.block(), residual);
        var total = anchor.fraction().add(residual);
        if (total.floor().signum() == 0) return new Phase(anchor.block(), total);
        // Both fractions are below one, so at most one block can be crossed.
        int next = anchor.block() + 1;
        return new Phase(next == width ? 0 : next, total.subtract(ExactDecimal.ONE));
    }

    public record Phase(int block, ExactDecimal fraction) { }
    public record Cell(BigInteger index, int offset) { }
}
