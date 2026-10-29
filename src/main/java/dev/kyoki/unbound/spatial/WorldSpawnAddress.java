package dev.kyoki.unbound.spatial;

import java.util.Objects;

/** Exact global spawn address; metadata storage and ticket authority remain engine-owned. */
public record WorldSpawnAddress(SimulationOrigin frame, LogicalBlockKey logical) {
    public WorldSpawnAddress {
        Objects.requireNonNull(frame); Objects.requireNonNull(logical);
        PhysicalBlockPosition.fromLogical(frame, logical);
    }
    public static WorldSpawnAddress capture(SimulationOrigin frame, PhysicalBlockPosition physical) {
        Objects.requireNonNull(physical);
        return new WorldSpawnAddress(frame, frame.blockKey(physical.x(), physical.y(), physical.z()));
    }
    public WorldSpawnAddress project(SimulationOrigin target) { return new WorldSpawnAddress(target, logical); }
    public PhysicalBlockPosition physical() { return PhysicalBlockPosition.fromLogical(frame, logical); }
    public PhysicalChunkPosition column() {
        var position=physical();
        return new PhysicalChunkPosition(Math.floorDiv(position.x(),PhysicalChunkPosition.CHUNK_BLOCKS),
                Math.floorDiv(position.z(),PhysicalChunkPosition.CHUNK_BLOCKS));
    }
}
