package dev.kyoki.unbound.spatial;

import java.util.Objects;

/** Exact address staging only. No native holder/chunk or world is published. */
public final class ChunkDestinationCoordinates {
    private ChunkDestinationCoordinates() { }
    public static Projection project(RebasePlan plan, long sourcePacked) {
        Objects.requireNonNull(plan, "plan");
        for (var frame : new SimulationOrigin[]{plan.before(), plan.after()})
            if (frame.sectorX().getClass() != java.math.BigInteger.class
                    || frame.sectorZ().getClass() != java.math.BigInteger.class)
                throw new IllegalArgumentException("Chunk destination requires exact immutable integer coordinates");
        var before = new PhysicalChunkPosition((int) sourcePacked, (int) (sourcePacked >>> 32));
        var logical = plan.before().chunkKey(before);
        var shift = new ChunkFrameShift(plan.before(), plan.after(), logical);
        var after = shift.targetChunk();
        return new Projection(logical, before, after, pack(after));
    }
    public static long pack(PhysicalChunkPosition position) {
        return (position.x() & 0xffffffffL) | ((position.z() & 0xffffffffL) << 32);
    }
    public record Projection(LogicalChunkKey logical, PhysicalChunkPosition before,
            PhysicalChunkPosition after, long destinationPacked) { }
}
