package dev.kyoki.unbound.spatial;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Exact logical placement cell, with only checked neighbouring physical projections exposed to vanilla. */
public final class GenerationStructureCell {
    private final int spacing;
    private final int physicalX, physicalZ;

    private GenerationStructureCell(SimulationOrigin origin, ExactInteger baseX, ExactInteger baseZ, int spacing) {
        this.spacing = spacing;
        ExactInteger sectorChunks = ExactInteger.of(FrameConstants.SECTOR_CHUNKS);
        ExactInteger x = baseX.subtract(origin.sectorX().multiply(sectorChunks)).multiply(ExactInteger.of(16));
        ExactInteger z = baseZ.subtract(origin.sectorZ().multiply(sectorChunks)).multiply(ExactInteger.of(16));
        ExactInteger halo = ExactInteger.of(PhysicalPosition.HORIZONTAL_LIMIT
                + Math.multiplyExact(GenerationChunkPosition.QUERY_HALO_CHUNKS + spacing, 16));
        if (x.abs().compareTo(halo) > 0 || z.abs().compareTo(halo) > 0) throw new IllegalArgumentException("Structure cell is outside the physical neighbourhood");
        physicalX = x.intValueExact(); physicalZ = z.intValueExact();
    }

    private GenerationStructureCell(int physicalBlockX, int physicalBlockZ, int spacing) {
        int halo = Math.addExact(PhysicalPosition.HORIZONTAL_LIMIT,
                Math.multiplyExact(GenerationChunkPosition.QUERY_HALO_CHUNKS + spacing, 16));
        if (Math.abs((long) physicalBlockX) > halo || Math.abs((long) physicalBlockZ) > halo)
            throw new IllegalArgumentException("Structure cell is outside the physical neighbourhood");
        this.spacing = spacing;
        physicalX = physicalBlockX;
        physicalZ = physicalBlockZ;
    }

    public static GenerationStructureCell containing(SimulationOrigin origin, int physicalChunkX, int physicalChunkZ, int spacing) {
        if (spacing <= 0 || spacing > GenerationChunkPosition.MAX_SPACING_CHUNKS) throw new IllegalArgumentException("Invalid native structure spacing");
        LogicalChunkKey chunk = GenerationChunkPosition.query(physicalChunkX, physicalChunkZ).logical(origin);
        // The Euclidean offset already identifies the exact cell base. Reconstructing it as
        // quotient*spacing needlessly realigns a potentially enormous periodic quotient.
        return new GenerationStructureCell(origin, chunk.x().subtract(ExactInteger.of(GridMath.floorOffset(chunk.x(), spacing))),
                chunk.z().subtract(ExactInteger.of(GridMath.floorOffset(chunk.z(), spacing))), spacing);
    }

    /** A captured exact chart; repeated headers need only finite modular offsets after its first lookup per spacing. */
    public static final class Grid {
        private final ExactInteger sectorX, sectorZ;
        private final ConcurrentMap<Integer, Offsets> offsets = new ConcurrentHashMap<>();

        public Grid(SimulationOrigin origin) {
            Objects.requireNonNull(origin, "origin");
            sectorX = origin.sectorX();
            sectorZ = origin.sectorZ();
        }

        public GenerationStructureCell containing(int physicalChunkX, int physicalChunkZ, int spacing) {
            if (spacing <= 0 || spacing > GenerationChunkPosition.MAX_SPACING_CHUNKS)
                throw new IllegalArgumentException("Invalid native structure spacing");
            GenerationChunkPosition.checkQuery(physicalChunkX, physicalChunkZ);
            // For C chunks per sector, replacing the sector index by its remainder
            // modulo spacing/gcd(C, spacing) shifts the base by whole cells only.
            int width = spacing / Math.min(Integer.lowestOneBit(spacing), FrameConstants.SECTOR_CHUNKS);
            Offsets residue = width == 1 ? Offsets.ZERO : offsets.get(width);
            if (residue == null) residue = offsets.computeIfAbsent(width, size -> new Offsets(
                    Math.multiplyExact(GridMath.floorOffset(sectorX, size), FrameConstants.SECTOR_CHUNKS),
                    Math.multiplyExact(GridMath.floorOffset(sectorZ, size), FrameConstants.SECTOR_CHUNKS)));
            int x = Math.floorMod(Math.addExact(physicalChunkX, residue.x()), spacing);
            int z = Math.floorMod(Math.addExact(physicalChunkZ, residue.z()), spacing);
            return new GenerationStructureCell(Math.multiplyExact(physicalChunkX - x, 16),
                    Math.multiplyExact(physicalChunkZ - z, 16), spacing);
        }

        private record Offsets(int x, int z) {
            static final Offsets ZERO = new Offsets(0, 0);
        }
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
