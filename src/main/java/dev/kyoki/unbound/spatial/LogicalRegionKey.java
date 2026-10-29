package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Grouped logical identity only; this does not introduce a custom storage format. */
public record LogicalRegionKey(SpaceId space, BigInteger x, BigInteger z) {
    public static final int REGION_CHUNKS = 32;
    public LogicalRegionKey {
        Objects.requireNonNull(space, "space"); Objects.requireNonNull(x, "x"); Objects.requireNonNull(z, "z");
    }
    public LogicalChunkKey chunk(int localX, int localZ) {
        if (localX < 0 || localX >= REGION_CHUNKS || localZ < 0 || localZ >= REGION_CHUNKS) {
            throw new IllegalArgumentException("Chunk outside region");
        }
        BigInteger size = BigInteger.valueOf(REGION_CHUNKS);
        return new LogicalChunkKey(space, x.multiply(size).add(BigInteger.valueOf(localX)),
                z.multiply(size).add(BigInteger.valueOf(localZ)));
    }
}
