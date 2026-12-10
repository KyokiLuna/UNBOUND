package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Groups horizontal chunk slots under one logical region and, in compact slab storage, one exact Y sector. */
public record LogicalRegionKey(SpaceId space, ExactInteger x, ExactInteger z, ExactInteger storageSlab) {
    public static final int REGION_CHUNKS = 32;
    public LogicalRegionKey(SpaceId space,BigInteger x,BigInteger z) { this(space,ExactInteger.of(x),ExactInteger.of(z)); }
    public LogicalRegionKey(SpaceId space, ExactInteger x, ExactInteger z) { this(space, x, z, null); }
    public LogicalRegionKey {
        Objects.requireNonNull(space, "space"); Objects.requireNonNull(x, "x"); Objects.requireNonNull(z, "z");
    }
    @Override public int hashCode() {
        int horizontal = 31 * (31 * space.hashCode() + x.hashCode()) + z.hashCode();
        return storageSlab == null ? horizontal : 31 * horizontal + storageSlab.hashCode();
    }

    public LogicalChunkKey chunk(int localX, int localZ) {
        if (localX < 0 || localX >= REGION_CHUNKS || localZ < 0 || localZ >= REGION_CHUNKS) {
            throw new IllegalArgumentException("Chunk outside region");
        }
        ExactInteger size = ExactInteger.of(REGION_CHUNKS);
        return new LogicalChunkKey(space, x.multiply(size).add(ExactInteger.of(localX)),
                z.multiply(size).add(ExactInteger.of(localZ)), storageSlab);
    }
}
