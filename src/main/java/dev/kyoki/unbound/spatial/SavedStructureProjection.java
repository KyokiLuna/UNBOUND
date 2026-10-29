package dev.kyoki.unbound.spatial;

import java.util.Objects;

/** Exact horizontal arithmetic for a saved structure's explicit absolute addresses. */
public final class SavedStructureProjection {
    private final SimulationOrigin source, target;

    public SavedStructureProjection(SimulationOrigin source, SimulationOrigin target) {
        this.source = Objects.requireNonNull(source);
        this.target = Objects.requireNonNull(target);
        if (!source.space().equals(target.space())) {
            throw new IllegalArgumentException("Saved structure crossed spaces without a portal transform");
        }
    }

    public PhysicalBlockPosition point(int x, int y, int z) {
        new PhysicalBlockPosition(x, y, z);
        return PhysicalBlockPosition.fromLogical(target, source.blockKey(x, y, z));
    }

    public PhysicalChunkPosition chunk(int x, int z) {
        return target.physicalChunk(source.chunkKey(new PhysicalChunkPosition(x, z)));
    }

    public long packedChunk(long original) {
        var projected = chunk((int) original, (int) (original >>> 32));
        return (projected.x() & 0xffffffffL) | ((projected.z() & 0xffffffffL) << 32);
    }

    /** Vanilla's installed structure reader keeps references only within eight chunks. */
    public long packedReference(long original, PhysicalChunkPosition column) {
        Objects.requireNonNull(column);
        int x = (int) original, z = (int) (original >>> 32);
        if (Math.abs((long) x - column.x()) > 8 || Math.abs((long) z - column.z()) > 8) {
            throw new IllegalArgumentException("Saved structure reference exceeds its native source radius");
        }
        return packedChunk(original);
    }

    public int[] box(int[] original) {
        Objects.requireNonNull(original);
        if (original.length != 6 || original[0] > original[3]
                || original[1] > original[4] || original[2] > original[5]) {
            throw new IllegalArgumentException("Saved structure has a malformed bounding box");
        }
        var minimum = point(original[0], original[1], original[2]);
        var maximum = point(original[3], original[4], original[5]);
        return new int[] {minimum.x(), minimum.y(), minimum.z(),
                maximum.x(), maximum.y(), maximum.z()};
    }
}
