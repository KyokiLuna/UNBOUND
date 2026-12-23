package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;

/** Exact finite-radius proximity never expands or narrows an enormous logical displacement. */
public final class LogicalProximity {
    private static final ExactDecimal HALF = ExactDecimal.parse("0.5");
    private static final ExactInteger LOCAL_SCALE = ExactInteger.of(8192);
    private LogicalProximity() { }

    /** Dedicated spawn protection uses an inclusive square of block columns and ignores altitude. */
    public static boolean withinHorizontalSquare(GameplayPosition first, GameplayPosition second, int radius) {
        if (radius < 0) throw new IllegalArgumentException("Invalid protection radius");
        if (!first.space().equals(second.space())) return false;
        return withinColumns(first.x(), second.x(), radius) && withinColumns(first.z(), second.z(), radius);
    }

    private static boolean withinColumns(LogicalAxis first, LogicalAxis second, int radius) {
        int size = LogicalAxis.SECTOR_BLOCKS;
        int nearby = radius / size + 1;
        if (!first.sector().hasBoundedDifference(second.sector(), -nearby, nearby)) return false;
        int sectors = first.sector().boundedDifference(second.sector(), -nearby, nearby);
        long blocks = (long)sectors * size + first.block() - second.block();
        return Math.abs(blocks) <= radius;
    }

    /** Native BlockPos distance starts at the center of all three voxel axes. */
    public static boolean withinBlockCenter(GameplayPosition block, GameplayPosition position, double radius) {
        var center = new GameplayPosition(block.space(), LogicalAxis.ofBlock(block.x().absoluteBlock(), HALF),
                LogicalVerticalAxis.ofBlock(block.y().absoluteBlock(), HALF), LogicalAxis.ofBlock(block.z().absoluteBlock(), HALF));
        return within(center, position, radius);
    }

    /** Fence remote spawn checks in sector units before constructing any exact decimal positions. */
    public static boolean withinBlockCenter(GameplayPosition block, SimulationOrigin horizontal,
                                             VerticalOrigin vertical, double x, double y, double z, double radius) {
        if (!block.space().equals(horizontal.space())) return false;
        if (radius >= 0 && radius < Integer.MAX_VALUE) {
            if (!sectorsMayOverlap(block.x().sector(), horizontal.sectorX(), x, radius, LogicalAxis.SECTOR_BLOCKS)
                    || !sectorsMayOverlap(block.z().sector(), horizontal.sectorZ(), z, radius, LogicalAxis.SECTOR_BLOCKS)
                    || !sectorsMayOverlap(block.y().sector(), vertical.sector(),
                            y + vertical.pageOffset() * VerticalOrigin.PAGE_BLOCKS, radius, FrameConstants.Y_SECTOR_BLOCKS)) {
                return false;
            }
        }
        return withinBlockCenter(block,
                GameplayPosition.capture(horizontal.space(), horizontal.sectorX(), vertical, horizontal.sectorZ(), x, y, z), radius);
    }

    private static boolean sectorsMayOverlap(ExactInteger target, ExactInteger origin, double axis, double radius, int unit) {
        int minimum = (int) Math.floor((axis - radius) / unit);
        int maximum = (int) Math.floor((axis + radius) / unit);
        return target.hasBoundedDifference(origin, minimum, maximum);
    }

    /** Matches the strict sphere boundary used by vanilla's native position-distance predicate. */
    public static boolean within(GameplayPosition first, GameplayPosition second, double radius) {
        return within(first, second, radius, false);
    }

    static boolean withinInclusive(GameplayPosition first, GameplayPosition second, double radius) {
        return within(first, second, radius, true);
    }

    private static boolean within(GameplayPosition first, GameplayPosition second, double radius, boolean inclusive) {
        if (!Double.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid proximity radius");
        if (!first.space().equals(second.space()) || radius == 0 && !inclusive) return false;
        if (radius < Integer.MAX_VALUE) {
            int horizontal = (int)(radius / LogicalAxis.SECTOR_BLOCKS) + 1;
            int vertical = (int)(radius / FrameConstants.Y_SECTOR_BLOCKS) + 1;
            if (!first.x().sector().hasBoundedDifference(second.x().sector(), -horizontal, horizontal)
                    || !first.y().sector().hasBoundedDifference(second.y().sector(), -vertical, vertical)
                    || !first.z().sector().hasBoundedDifference(second.z().sector(), -horizontal, horizontal)) return false;
            // Each fraction is in [0, 1), so |delta| is strictly less than |floor delta| + 1.
            // Once each floor distance is <= r, three (r + 1)^2 terms fit in a signed long here.
            if (radius == Math.rint(radius) && radius <= (1 << 30)) {
                long r = (long)radius;
                long dx = Math.abs((long)first.x().sector().boundedDifference(second.x().sector(), -horizontal, horizontal)
                        * LogicalAxis.SECTOR_BLOCKS + first.x().block() - second.x().block());
                long dy = Math.abs((long)first.y().sector().boundedDifference(second.y().sector(), -vertical, vertical)
                        * LogicalVerticalAxis.SECTOR_BLOCKS + first.y().block() - second.y().block());
                long dz = Math.abs((long)first.z().sector().boundedDifference(second.z().sector(), -horizontal, horizontal)
                        * LogicalAxis.SECTOR_BLOCKS + first.z().block() - second.z().block());
                if (dx > r || dy > r || dz > r) return false;
                if (square(dx + 1) + square(dy + 1) + square(dz + 1) <= r*r) return true;
            }
        }
        var limit = ExactDecimal.of(radius);
        var x = ExactDecimal.of(first.x().absoluteBlock().subtract(second.x().absoluteBlock()))
                .add(first.x().fraction()).subtract(second.x().fraction());
        if (outside(x.abs(), limit, inclusive)) return false;
        var y = ExactDecimal.of(first.y().absoluteBlock().subtract(second.y().absoluteBlock()))
                .add(first.y().fraction()).subtract(second.y().fraction());
        if (outside(y.abs(), limit, inclusive)) return false;
        var z = ExactDecimal.of(first.z().absoluteBlock().subtract(second.z().absoluteBlock()))
                .add(first.z().fraction()).subtract(second.z().fraction());
        if (outside(z.abs(), limit, inclusive)) return false;
        // Only bounded local differences reach this exact decimal product. Avoid building
        // an enormous rational for every digit of a long finite displacement. Sparse and
        // nonterminating descriptors retain the general arithmetic path below.
        if (radius < Integer.MAX_VALUE && localDecimal(x) && localDecimal(y) && localDecimal(z)) {
            var sum = square(x.toBigDecimalExact()).add(square(y.toBigDecimalExact())).add(square(z.toBigDecimalExact()));
            int order = sum.compareTo(square(limit.toBigDecimalExact()));
            return order < 0 || inclusive && order == 0;
        }
        return !outside(x.multiply(x).add(y.multiply(y)).add(z.multiply(z)), limit.multiply(limit), inclusive);
    }

    private static boolean localDecimal(ExactDecimal value) {
        return value.explicitRatio() == null && value.scaleExact().compareTo(LOCAL_SCALE) <= 0;
    }

    private static long square(long n) { return n * n; }
    private static BigDecimal square(BigDecimal n) { return n.multiply(n); }

    private static boolean outside(ExactDecimal value, ExactDecimal limit, boolean inclusive) {
        int order = value.compareTo(limit);
        return order > 0 || order == 0 && !inclusive;
    }
}
