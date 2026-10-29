package dev.kyoki.unbound.spatial;

import java.util.Objects;

/**
 * Relocates one logical chunk between two explicit, bounded frames. This is a
 * coordinate calculation only; it does not move or install engine state.
 */
public final class ChunkFrameShift {
    private final SimulationOrigin source;
    private final SimulationOrigin target;
    private final LogicalChunkKey logicalChunk;
    private final PhysicalChunkPosition sourceChunk;
    private final PhysicalChunkPosition targetChunk;
    private final int deltaX;
    private final int deltaZ;

    public ChunkFrameShift(SimulationOrigin source, SimulationOrigin target, LogicalChunkKey logicalChunk) {
        this.source = Objects.requireNonNull(source, "source");
        this.target = Objects.requireNonNull(target, "target");
        this.logicalChunk = Objects.requireNonNull(logicalChunk, "logicalChunk");
        if (!source.space().equals(target.space())) {
            throw new IllegalArgumentException("Cross-space relocation requires a portal transform");
        }
        sourceChunk = source.physicalChunk(logicalChunk);
        targetChunk = target.physicalChunk(logicalChunk);
        deltaX = blockDelta(sourceChunk.x(), targetChunk.x());
        deltaZ = blockDelta(sourceChunk.z(), targetChunk.z());
    }

    public SimulationOrigin source() { return source; }
    public SimulationOrigin target() { return target; }
    public LogicalChunkKey logicalChunk() { return logicalChunk; }
    public PhysicalChunkPosition sourceChunk() { return sourceChunk; }
    public PhysicalChunkPosition targetChunk() { return targetChunk; }
    public int deltaX() { return deltaX; }
    public int deltaZ() { return deltaZ; }

    public int translateBlockX(int physicalX) { return translateBlock(physicalX, deltaX); }
    public int translateBlockZ(int physicalZ) { return translateBlock(physicalZ, deltaZ); }

    public Projection project(PhysicalPosition position) {
        return project(source.toLogical(Objects.requireNonNull(position, "position")));
    }

    /**
     * Reproject retained authority rather than deriving it from a rounded prior
     * projection. Both frames must contain the logical position.
     */
    public Projection project(LogicalPosition position) {
        Objects.requireNonNull(position, "position");
        source.toPhysical(position);
        return new Projection(position, target.toPhysical(position));
    }

    private static int blockDelta(int sourceChunk, int targetChunk) {
        return Math.multiplyExact(Math.subtractExact(targetChunk, sourceChunk), PhysicalChunkPosition.CHUNK_BLOCKS);
    }

    private static int translateBlock(int block, int delta) {
        requireBlock(block);
        int translated = Math.addExact(block, delta);
        requireBlock(translated);
        return translated;
    }

    private static void requireBlock(int block) {
        if (block < -PhysicalPosition.HORIZONTAL_LIMIT || block >= PhysicalPosition.HORIZONTAL_LIMIT) {
            throw new IllegalArgumentException("Block outside the physical simulation envelope");
        }
    }

    public record Projection(LogicalPosition logical, PhysicalPosition physical) { }
}
