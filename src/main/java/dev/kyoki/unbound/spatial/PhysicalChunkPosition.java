package dev.kyoki.unbound.spatial;

/** Chunk column inside the bounded horizontal simulation envelope. */
public record PhysicalChunkPosition(int x, int z) {
    public static final int CHUNK_BLOCKS = 16;
    public static final int LIMIT = PhysicalPosition.HORIZONTAL_LIMIT / CHUNK_BLOCKS;
    public PhysicalChunkPosition {
        if (x < -LIMIT || x >= LIMIT || z < -LIMIT || z >= LIMIT) {
            throw new IllegalArgumentException("Chunk outside the physical simulation envelope");
        }
    }
}
