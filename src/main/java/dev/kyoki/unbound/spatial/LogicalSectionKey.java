package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** One authoritative 16x16x16 logical section, independent of every physical working window. */
public record LogicalSectionKey(SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z) {
    public static final int BLOCKS = 16;

    public LogicalSectionKey {
        Objects.requireNonNull(space, "space");
        Objects.requireNonNull(x, "x"); Objects.requireNonNull(y, "y"); Objects.requireNonNull(z, "z");
    }

    public LogicalSectionKey(SpaceId space, BigInteger x, BigInteger y, BigInteger z) {
        this(space, ExactInteger.of(x), ExactInteger.of(y), ExactInteger.of(z));
    }

    public static LogicalSectionKey containing(GameplayPosition block) {
        return new LogicalSectionKey(block.space(), GridMath.split(block.x().absoluteBlock(), BLOCKS).index(),
                GridMath.split(block.y().absoluteBlock(), BLOCKS).index(), GridMath.split(block.z().absoluteBlock(), BLOCKS).index());
    }

    public static LogicalSectionKey inFrame(SimulationOrigin horizontal, VerticalOrigin vertical,
            int physicalChunkX, int physicalSectionY, int physicalChunkZ) {
        var column = horizontal.chunkKey(new PhysicalChunkPosition(physicalChunkX, physicalChunkZ));
        var y = GridMath.split(vertical.originBlock(), BLOCKS).index().add(ExactInteger.of(physicalSectionY));
        return new LogicalSectionKey(horizontal.space(), column.x(), y, column.z());
    }

    public LogicalChunkKey column() { return new LogicalChunkKey(space, x, z); }

    public GameplayPosition block(int localX, int localY, int localZ) {
        if (localX < 0 || localX >= BLOCKS || localY < 0 || localY >= BLOCKS || localZ < 0 || localZ >= BLOCKS)
            throw new IllegalArgumentException("Block outside section");
        var size = ExactInteger.of(BLOCKS);
        return GameplayPosition.blocks(space, x.multiply(size).add(ExactInteger.of(localX)),
                y.multiply(size).add(ExactInteger.of(localY)), z.multiply(size).add(ExactInteger.of(localZ)));
    }
}
