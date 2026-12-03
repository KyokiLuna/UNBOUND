package dev.kyoki.unbound.gameplay;

import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

/** Native travel preparation requests FULL terrain without draining tasks on the server thread. */
public final class TravelChunkRequests {
    private TravelChunkRequests() { }

    /** Request on the server thread. The caller owns any additional ticket and the captured-frame fence. */
    public static CompletableFuture<Chunk> full(ServerWorld world, ChunkPos pos) {
        if (!world.getServer().isOnThread()) throw new IllegalStateException("Travel chunk requests require the server thread");
        try {
            return world.getChunkManager().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
                    .thenApply(result -> result.left().orElseThrow(() -> new IllegalStateException("Travel chunk unloaded: " + pos)));
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }
}
