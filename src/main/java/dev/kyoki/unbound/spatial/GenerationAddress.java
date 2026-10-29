package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Exact generation tile identity and its bounded local sample address, captured before asynchronous work starts. */
public record GenerationAddress(BigInteger tileX, BigInteger tileZ, int localX, int localZ, BigInteger ySector) {
    public GenerationAddress {
        Objects.requireNonNull(tileX, "tileX");
        Objects.requireNonNull(tileZ, "tileZ");
        Objects.requireNonNull(ySector, "ySector");
        if (localX < 0 || localX >= GenerationAtlas.TILE_BLOCKS || localZ < 0 || localZ >= GenerationAtlas.TILE_BLOCKS)
            throw new IllegalArgumentException("Generation offsets must be canonical tile-local coordinates");
    }

    public BigInteger logicalX() { return tileX.multiply(BigInteger.valueOf(GenerationAtlas.TILE_BLOCKS)).add(BigInteger.valueOf(localX)); }
    public BigInteger logicalZ() { return tileZ.multiply(BigInteger.valueOf(GenerationAtlas.TILE_BLOCKS)).add(BigInteger.valueOf(localZ)); }
    public BigInteger logicalY(int physicalY) { return ySector.multiply(BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS)).add(BigInteger.valueOf(physicalY)); }
}
