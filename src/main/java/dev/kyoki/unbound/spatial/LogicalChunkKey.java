package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Horizontal chunk-column identity; never packed into vanilla's long ChunkPos key. */
public record LogicalChunkKey(SpaceId space, ExactInteger x, ExactInteger z) {
    public LogicalChunkKey(SpaceId space,BigInteger x,BigInteger z) { this(space,ExactInteger.of(x),ExactInteger.of(z)); }
    public LogicalChunkKey {
        Objects.requireNonNull(space, "space"); Objects.requireNonNull(x, "x"); Objects.requireNonNull(z, "z");
    }
    public static LogicalChunkKey containing(LogicalBlockKey block) {
        return new LogicalChunkKey(block.space(), GridMath.split(block.x(), PhysicalChunkPosition.CHUNK_BLOCKS).index(),
                GridMath.split(block.z(), PhysicalChunkPosition.CHUNK_BLOCKS).index());
    }
    public LogicalBlockKey block(int localX, int y, int localZ) {
        if (localX < 0 || localX >= PhysicalChunkPosition.CHUNK_BLOCKS || localZ < 0 || localZ >= PhysicalChunkPosition.CHUNK_BLOCKS) throw new IllegalArgumentException("Block outside chunk");
        ExactInteger size = ExactInteger.of(PhysicalChunkPosition.CHUNK_BLOCKS);
        return new LogicalBlockKey(space, x.multiply(size).add(ExactInteger.of(localX)), y,
                z.multiply(size).add(ExactInteger.of(localZ)));
    }
    public RegionAddress regionAddress() {
        var rx = GridMath.split(x, LogicalRegionKey.REGION_CHUNKS);
        var rz = GridMath.split(z, LogicalRegionKey.REGION_CHUNKS);
        return new RegionAddress(new LogicalRegionKey(space, rx.index(), rz.index()), rx.offset(), rz.offset());
    }
    public record RegionAddress(LogicalRegionKey region, int localX, int localZ) {
        public RegionAddress {
            Objects.requireNonNull(region, "region");
            if (localX < 0 || localX >= LogicalRegionKey.REGION_CHUNKS || localZ < 0 || localZ >= LogicalRegionKey.REGION_CHUNKS) {
                throw new IllegalArgumentException("Chunk outside region address");
            }
        }
    }
}
