package dev.kyoki.unbound.spatial;

/** Exact finite-radius proximity never expands or narrows an enormous logical displacement. */
public final class LogicalProximity {
    private static final ExactDecimal HALF = ExactDecimal.parse("0.5");
    private LogicalProximity() { }

    /** Dedicated spawn protection uses an inclusive square of block columns and ignores altitude. */
    public static boolean withinHorizontalSquare(GameplayPosition first, GameplayPosition second, int radius) {
        if (radius < 0) throw new IllegalArgumentException("Invalid protection radius");
        if (!first.space().equals(second.space())) return false;
        var limit = ExactInteger.of(radius);
        return first.x().absoluteBlock().subtract(second.x().absoluteBlock()).abs().compareTo(limit) <= 0
                && first.z().absoluteBlock().subtract(second.z().absoluteBlock()).abs().compareTo(limit) <= 0;
    }

    /** Native BlockPos distance starts at the center of all three voxel axes. */
    public static boolean withinBlockCenter(GameplayPosition block, GameplayPosition position, double radius) {
        var center = new GameplayPosition(block.space(), LogicalAxis.ofBlock(block.x().absoluteBlock(), HALF),
                LogicalVerticalAxis.ofBlock(block.y().absoluteBlock(), HALF), LogicalAxis.ofBlock(block.z().absoluteBlock(), HALF));
        return within(center, position, radius);
    }

    /** Matches the strict sphere boundary used by vanilla's native position-distance predicate. */
    public static boolean within(GameplayPosition first, GameplayPosition second, double radius) {
        if (!Double.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid proximity radius");
        if (!first.space().equals(second.space()) || radius == 0) return false;
        var limit = ExactDecimal.of(radius);
        var x = ExactDecimal.of(first.x().absoluteBlock().subtract(second.x().absoluteBlock()))
                .add(first.x().fraction()).subtract(second.x().fraction());
        if (x.abs().compareTo(limit) >= 0) return false;
        var y = ExactDecimal.of(first.y().absoluteBlock().subtract(second.y().absoluteBlock()))
                .add(first.y().fraction()).subtract(second.y().fraction());
        if (y.abs().compareTo(limit) >= 0) return false;
        var z = ExactDecimal.of(first.z().absoluteBlock().subtract(second.z().absoluteBlock()))
                .add(first.z().fraction()).subtract(second.z().fraction());
        if (z.abs().compareTo(limit) >= 0) return false;
        return x.multiply(x).add(y.multiply(y)).add(z.multiply(z)).compareTo(limit.multiply(limit)) < 0;
    }
}
