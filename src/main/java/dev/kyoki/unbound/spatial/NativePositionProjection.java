package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/** Closest native double within the exact logical voxel and strict vanilla envelope. */
public final class NativePositionProjection {
    private static final BigInteger SIZE = BigInteger.valueOf(LogicalAxis.SECTOR_BLOCKS);
    private static final BigInteger LIMIT = BigInteger.valueOf(PhysicalPosition.HORIZONTAL_LIMIT);
    public enum Limit { NONE, AT_MOST_EXACT, AT_LEAST_EXACT }
    private NativePositionProjection() { }

    public static PhysicalPosition project(SimulationOrigin frame, LogicalPosition logical) {
        return project(frame, logical, Limit.NONE, Limit.NONE);
    }

    public static PhysicalPosition project(SimulationOrigin frame, LogicalPosition logical, Limit xLimit, Limit zLimit) {
        Objects.requireNonNull(xLimit); Objects.requireNonNull(zLimit);
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(logical, "logical");
        if (!frame.space().equals(logical.space())) {
            throw new IllegalArgumentException("Cross-space projection requires validated transfer authority");
        }
        return new PhysicalPosition(axis(frame.sectorX(), logical.x(), xLimit), logical.y(), axis(frame.sectorZ(), logical.z(), zLimit));
    }

    private static double axis(BigInteger sector, LogicalAxis logical, Limit limit) {
        BigInteger block = logical.absoluteBlock().subtract(sector.multiply(SIZE));
        if (block.compareTo(LIMIT.negate()) < 0 || block.compareTo(LIMIT) >= 0) {
            throw new IllegalArgumentException("Logical position is outside this simulation window");
        }
        int localBlock = block.intValueExact();
        BigDecimal exact = BigDecimal.valueOf(localBlock).add(logical.fraction());
        double result = exact.doubleValue(); // UNBOUND-ALLOW: logical->physical boundary; range-checked to the +-30M window above, rounding corrected below
        if (limit == Limit.AT_MOST_EXACT && new BigDecimal(result).compareTo(exact) > 0) result = Math.nextDown(result);
        if (limit == Limit.AT_LEAST_EXACT && new BigDecimal(result).compareTo(exact) < 0) result = Math.nextUp(result);
        // At the upper face, nearest rounding can change block/chunk/section identity.
        // All local integer faces are exactly representable within this envelope.
        if (Math.floor(result) > localBlock) result = Math.nextDown(result);
        if (result == -PhysicalPosition.HORIZONTAL_LIMIT && logical.fraction().signum() > 0) {
            result = Math.nextUp(result);
        }
        if (limit == Limit.AT_MOST_EXACT && new BigDecimal(result).compareTo(exact) > 0
                || limit == Limit.AT_LEAST_EXACT && new BigDecimal(result).compareTo(exact) < 0)
            throw new IllegalArgumentException("Native voxel has no projection inside the witnessed collision limit");
        if (Math.floor(result) != localBlock) throw new IllegalArgumentException("Native projection lost logical voxel identity");
        return result;
    }
}
