package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import java.io.Closeable;
import java.io.IOException;
import java.util.Optional;

/** Durable storage behind the warm tier. Implementations must make each call atomic: old value or new value, never a mix. */
public interface ColdBacking extends Closeable {
    Optional<StoredChunk> read(LogicalChunkKey key) throws IOException;
    boolean contains(LogicalChunkKey key) throws IOException;
    void write(LogicalChunkKey key, byte[] payload, int worldgenVersion) throws IOException;
    /** Removes the chunk; a no-op (writing nothing) if it is not stored. */
    void delete(LogicalChunkKey key) throws IOException;
    /** Makes everything written so far durable (matters in BATCH durability). */
    void sync() throws IOException;
}
