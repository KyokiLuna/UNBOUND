package dev.kyoki.unbound.spatial;


import java.util.Objects;

/** Exact generation tile identity and its bounded local sample address, captured before asynchronous work starts. */
public record GenerationAddress(ExactInteger tileX, ExactInteger tileZ, int localX, int localZ, ExactInteger ySector, int yPageOffset) {
    public GenerationAddress(ExactInteger tileX, ExactInteger tileZ, int localX, int localZ, ExactInteger ySector) {
        this(tileX, tileZ, localX, localZ, ySector, 0);
    }
    public GenerationAddress(java.math.BigInteger tileX,java.math.BigInteger tileZ,int localX,int localZ,java.math.BigInteger ySector) {
        this(ExactInteger.of(tileX),ExactInteger.of(tileZ),localX,localZ,ExactInteger.of(ySector));
    }
    public GenerationAddress {
        Objects.requireNonNull(tileX, "tileX");
        Objects.requireNonNull(tileZ, "tileZ");
        Objects.requireNonNull(ySector, "ySector");
        var vertical = new VerticalOrigin(ySector, yPageOffset);
        ySector = vertical.sector();
        yPageOffset = vertical.pageOffset();
        if (localX < 0 || localX >= GenerationAtlas.TILE_BLOCKS || localZ < 0 || localZ >= GenerationAtlas.TILE_BLOCKS)
            throw new IllegalArgumentException("Generation offsets must be canonical tile-local coordinates");
    }

    public ExactInteger logicalX() { return tileX.multiply(ExactInteger.of(GenerationAtlas.TILE_BLOCKS)).add(ExactInteger.of(localX)); }
    public ExactInteger logicalZ() { return tileZ.multiply(ExactInteger.of(GenerationAtlas.TILE_BLOCKS)).add(ExactInteger.of(localZ)); }
    public VerticalOrigin verticalOrigin() { return new VerticalOrigin(ySector, yPageOffset); }
    public ExactInteger logicalY(int physicalY) { return verticalOrigin().originBlock().add(ExactInteger.of(physicalY)); }
}
