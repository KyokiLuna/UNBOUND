package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Exact bounded block projection; horizontal arithmetic stays in the spatial kernel. */
public record PhysicalBlockPosition(int x, int y, int z) {
    public PhysicalBlockPosition {
        if (x < -PhysicalPosition.HORIZONTAL_LIMIT || x >= PhysicalPosition.HORIZONTAL_LIMIT
                || z < -PhysicalPosition.HORIZONTAL_LIMIT || z >= PhysicalPosition.HORIZONTAL_LIMIT) {
            throw new IllegalArgumentException("Block outside the physical simulation envelope");
        }
    }

    public static PhysicalBlockPosition fromLogical(SimulationOrigin frame, LogicalBlockKey block) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(block, "block");
        if (!frame.space().equals(block.space())) throw new IllegalArgumentException("Block crossed spaces");
        var size = BigInteger.valueOf(LogicalAxis.SECTOR_BLOCKS);
        var x = block.x().subtract(frame.sectorX().multiply(size));
        var z = block.z().subtract(frame.sectorZ().multiply(size));
        var limit = BigInteger.valueOf(PhysicalPosition.HORIZONTAL_LIMIT);
        if (x.compareTo(limit.negate()) < 0 || x.compareTo(limit) >= 0
                || z.compareTo(limit.negate()) < 0 || z.compareTo(limit) >= 0) {
            throw new IllegalArgumentException("Logical block is outside this simulation window");
        }
        return new PhysicalBlockPosition(x.intValueExact(), block.y(), z.intValueExact());
    }
}
