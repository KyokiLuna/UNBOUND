package dev.kyoki.unbound.spatial;

import java.math.BigInteger;

/** Exact logical placement cell, with only checked neighbouring physical projections exposed to vanilla. */
public final class GenerationStructureCell {
    private final SimulationOrigin origin;
    private final BigInteger baseX, baseZ;
    private final int spacing;
    private final int physicalX, physicalZ;

    private GenerationStructureCell(SimulationOrigin origin, BigInteger baseX, BigInteger baseZ, int spacing) {
        this.origin = origin;
        this.baseX = baseX;
        this.baseZ = baseZ;
        this.spacing = spacing;
        BigInteger sectorChunks = BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS);
        BigInteger x = baseX.subtract(origin.sectorX().multiply(sectorChunks)).multiply(BigInteger.valueOf(16));
        BigInteger z = baseZ.subtract(origin.sectorZ().multiply(sectorChunks)).multiply(BigInteger.valueOf(16));
        BigInteger halo = BigInteger.valueOf(PhysicalPosition.HORIZONTAL_LIMIT + Math.multiplyExact(spacing, 16));
        if (x.abs().compareTo(halo) > 0 || z.abs().compareTo(halo) > 0) throw new IllegalArgumentException("Structure cell is outside the physical neighbourhood");
        physicalX = x.intValueExact(); physicalZ = z.intValueExact();
    }

    public static GenerationStructureCell containing(SimulationOrigin origin, int physicalChunkX, int physicalChunkZ, int spacing) {
        if (spacing <= 0) throw new IllegalArgumentException("Nonpositive structure spacing");
        LogicalChunkKey chunk = origin.chunkKey(new PhysicalChunkPosition(physicalChunkX, physicalChunkZ));
        return new GenerationStructureCell(origin, GridMath.split(chunk.x(), spacing).index().multiply(BigInteger.valueOf(spacing)),
                GridMath.split(chunk.z(), spacing).index().multiply(BigInteger.valueOf(spacing)), spacing);
    }

    public int physicalBlockX() { return physicalX; }
    public int physicalBlockZ() { return physicalZ; }

    public PhysicalChunkPosition candidate(int x, int z) {
        if (x < 0 || z < 0 || x >= spacing || z >= spacing) throw new IllegalArgumentException("Candidate outside spacing cell");
        return origin.physicalChunk(new LogicalChunkKey(origin.space(), baseX.add(BigInteger.valueOf(x)), baseZ.add(BigInteger.valueOf(z))));
    }
}
