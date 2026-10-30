package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Grouped logical identity only; this does not introduce a custom storage format. */
public record LogicalRegionKey(SpaceId space, ExactInteger x, ExactInteger z) {
    public static final int REGION_CHUNKS = 32;
    public LogicalRegionKey(SpaceId space,BigInteger x,BigInteger z) { this(space,ExactInteger.of(x),ExactInteger.of(z)); }
    public LogicalRegionKey {
        Objects.requireNonNull(space, "space"); Objects.requireNonNull(x, "x"); Objects.requireNonNull(z, "z");
    }
    public LogicalChunkKey chunk(int localX, int localZ) {
        if (localX < 0 || localX >= REGION_CHUNKS || localZ < 0 || localZ >= REGION_CHUNKS) {
            throw new IllegalArgumentException("Chunk outside region");
        }
        ExactInteger size = ExactInteger.of(REGION_CHUNKS);
        return new LogicalChunkKey(space, x.multiply(size).add(ExactInteger.of(localX)),
                z.multiply(size).add(ExactInteger.of(localZ)));
    }
}
