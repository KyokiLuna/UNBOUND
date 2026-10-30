package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Objects;

/** Exact horizontal generation queries. Storage-slab aliases never change the canonical terrain dimension's identity. */
public final class GenerationChunkGeometry {
    private GenerationChunkGeometry() { }

    /** Lifts vanilla's finite origin-chart candidate; this is not a narrowing of an unbounded coordinate. */
    public static LogicalChunkKey atOrigin(SpaceId generationSpace, int chunkX, int chunkZ) {
        return new LogicalChunkKey(generationSpace, BigInteger.valueOf(chunkX), BigInteger.valueOf(chunkZ));
    }

    public static LogicalChunkKey logical(SimulationOrigin frame, SpaceId generationSpace, int physicalX, int physicalZ) {
        LogicalChunkKey storage = GenerationChunkPosition.query(physicalX, physicalZ).logical(frame);
        return new LogicalChunkKey(generationSpace, storage.x(), storage.z());
    }

    public static PhysicalChunkPosition physical(SimulationOrigin frame, SpaceId generationSpace, LogicalChunkKey candidate) {
        if (!generationSpace.equals(candidate.space())) throw new IllegalArgumentException("Cross-dimension generation candidate");
        return frame.physicalChunk(new LogicalChunkKey(frame.space(), candidate.x(), candidate.z()));
    }

    /** A candidate-anchored finite sampling chart; no absolute logical axis enters vanilla's biome search. */
    public static Chart chart(SimulationOrigin frame, SpaceId generationSpace, LogicalChunkKey candidate) {
        if (!generationSpace.equals(candidate.space())) throw new IllegalArgumentException("Cross-dimension generation candidate");
        var x = GridMath.split(candidate.x(), FrameConstants.SECTOR_CHUNKS);
        var z = GridMath.split(candidate.z(), FrameConstants.SECTOR_CHUNKS);
        return new Chart(new SimulationOrigin(frame.space(), x.index(), z.index()), new PhysicalChunkPosition(x.offset(), z.offset()));
    }

    public record Chart(SimulationOrigin origin, PhysicalChunkPosition candidate) { }

    /** Inclusive Chebyshev neighborhood, with a separately bounded adjustment margin and no radius-sum overflow. */
    public static boolean withinSquare(LogicalChunkKey candidate, LogicalChunkKey center, int radius, int margin) {
        Objects.requireNonNull(candidate, "candidate"); Objects.requireNonNull(center, "center");
        if (!candidate.space().equals(center.space())) throw new IllegalArgumentException("Cross-dimension generation query");
        if (radius < 0 || margin < 0) throw new IllegalArgumentException("Negative generation query radius");
        BigInteger reach = BigInteger.valueOf((long) radius + margin);
        return candidate.x().subtract(center.x()).abs().compareTo(reach) <= 0 && candidate.z().subtract(center.z()).abs().compareTo(reach) <= 0;
    }
}
