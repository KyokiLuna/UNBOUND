package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.entity.EntityPose;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

/** Native travel preparation requests FULL terrain without draining tasks on the server thread. */
public final class TravelChunkRequests {
    private static final ChunkTicketType<UUID> ARRIVAL = ChunkTicketType.create("unbound_arrival", UUID::compareTo);
    private TravelChunkRequests() { }

    /** Keep the landing column and any neighbors needed by the first pose scan until player admission.
     * The caller must check player and frame ownership in the server-thread callback. */
    static <T> CompletableFuture<T> withLanding(ServerPlayerEntity player, ServerWorld world,
                                                 PhysicalPosition at, Supplier<T> admit) {
        var chunks = world.getChunkManager();
        var held = new ArrayList<ChunkPos>(4);
        var ready = new ArrayList<CompletableFuture<Chunk>>(4);
        UUID owner = UUID.randomUUID();
        // Entity.wouldPoseNotCollide contracts by 1e-7 before BlockCollisionSpliterator
        // expands the scan by that epsilon and one whole block. Include the boundary.
        var box = player.getDimensions(EntityPose.STANDING).getBoxAt(at.x(), at.y(), at.z());
        int minX = (MathHelper.floor(box.minX - 1e-7) - 1) >> 4;
        int maxX = (MathHelper.floor(box.maxX + 1e-7) + 1) >> 4;
        int minZ = (MathHelper.floor(box.minZ - 1e-7) - 1) >> 4;
        int maxZ = (MathHelper.floor(box.maxZ + 1e-7) + 1) >> 4;
        try {
            for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
                var pos = new ChunkPos(x, z);
                chunks.addTicket(ARRIVAL, pos, 0, owner);
                held.add(pos);
            }
            for (var pos : held) ready.add(full(world, pos));
        } catch (RuntimeException failure) {
            for (var pos : held) chunks.removeTicket(ARRIVAL, pos, 0, owner);
            return CompletableFuture.failedFuture(failure);
        }
        return CompletableFuture.allOf(ready.toArray(CompletableFuture[]::new))
                .thenApplyAsync(ignored -> {
                    T result = admit.get();
                    // Player tickets propagate on later ticks. Bridge only the prepared footprint
                    // with vanilla's five-tick tickets before releasing our non-expiring ones.
                    if (player.getServerWorld() == world) {
                        for (var pos : held) chunks.addTicket(ChunkTicketType.POST_TELEPORT, pos, 0, player.getId());
                    }
                    return result;
                }, world.getServer())
                .whenCompleteAsync((result, failure) -> {
                    for (var pos : held) chunks.removeTicket(ARRIVAL, pos, 0, owner);
                }, world.getServer());
    }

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
