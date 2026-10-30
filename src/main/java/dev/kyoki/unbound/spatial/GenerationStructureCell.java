package dev.kyoki.unbound.spatial;



/** Exact logical placement cell, with only checked neighbouring physical projections exposed to vanilla. */
public final class GenerationStructureCell {
    private final SimulationOrigin origin;
    private final ExactInteger baseX, baseZ;
    private final int spacing;
    private final int physicalX, physicalZ;

    private GenerationStructureCell(SimulationOrigin origin, ExactInteger baseX, ExactInteger baseZ, int spacing) {
        this.origin = origin;
        this.baseX = baseX;
        this.baseZ = baseZ;
        this.spacing = spacing;
        ExactInteger sectorChunks = ExactInteger.of(FrameConstants.SECTOR_CHUNKS);
        ExactInteger x = baseX.subtract(origin.sectorX().multiply(sectorChunks)).multiply(ExactInteger.of(16));
        ExactInteger z = baseZ.subtract(origin.sectorZ().multiply(sectorChunks)).multiply(ExactInteger.of(16));
        ExactInteger halo = ExactInteger.of(PhysicalPosition.HORIZONTAL_LIMIT
                + Math.multiplyExact(GenerationChunkPosition.QUERY_HALO_CHUNKS + spacing, 16));
        if (x.abs().compareTo(halo) > 0 || z.abs().compareTo(halo) > 0) throw new IllegalArgumentException("Structure cell is outside the physical neighbourhood");
        physicalX = x.intValueExact(); physicalZ = z.intValueExact();
    }

    public static GenerationStructureCell containing(SimulationOrigin origin, int physicalChunkX, int physicalChunkZ, int spacing) {
        if (spacing <= 0 || spacing > GenerationChunkPosition.MAX_SPACING_CHUNKS) throw new IllegalArgumentException("Invalid native structure spacing");
        LogicalChunkKey chunk = GenerationChunkPosition.query(physicalChunkX, physicalChunkZ).logical(origin);
        // The Euclidean offset already identifies the exact cell base. Reconstructing it as
        // quotient*spacing needlessly realigns a potentially enormous periodic quotient.
        return new GenerationStructureCell(origin, chunk.x().subtract(ExactInteger.of(GridMath.split(chunk.x(), spacing).offset())),
                chunk.z().subtract(ExactInteger.of(GridMath.split(chunk.z(), spacing).offset())), spacing);
    }

    public int physicalBlockX() { return physicalX; }
    public int physicalBlockZ() { return physicalZ; }

    public PhysicalChunkPosition candidate(int x, int z) {
        var sampled = samplingCandidate(x, z);
        return new PhysicalChunkPosition(sampled.x(), sampled.z());
    }

    public GenerationChunkPosition samplingCandidate(int x, int z) {
        if (x < 0 || z < 0 || x >= spacing || z >= spacing) throw new IllegalArgumentException("Candidate outside spacing cell");
        // Constructor projection is already checked and exactly chunk-aligned, including negatives.
        // The private position constructor retains the same candidate-envelope check as project().
        return new GenerationChunkPosition(physicalX / PhysicalChunkPosition.CHUNK_BLOCKS + x,
                physicalZ / PhysicalChunkPosition.CHUNK_BLOCKS + z);
    }
}
