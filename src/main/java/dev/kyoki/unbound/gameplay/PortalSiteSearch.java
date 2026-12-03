package dev.kyoki.unbound.gameplay;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Round-robin native block probes with a shared budget across waiting portal travelers. */
final class PortalSiteSearch {
    private static final int PROBES_PER_TICK = 96;
    private static final long BUDGET_NANOS = 2_000_000L;
    private static final String EXHAUSTED = "No safe Nether portal exit nearby. Try building the source portal somewhere else.";
    private static final Map<MinecraftServer, ArrayDeque<Search<?>>> ACTIVE = new IdentityHashMap<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(PortalSiteSearch::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(PortalSiteSearch::cancel);
    }

    private PortalSiteSearch() { }

    static <T> CompletableFuture<T> schedule(ServerWorld world, Iterator<BlockPos> candidates,
            Function<BlockPos, Optional<T>> probe, Runnable fence) {
        var server = world.getServer();
        if (!server.isOnThread()) throw new IllegalStateException("Portal site searches require the server thread");
        if (!server.isRunning() || server.isStopped())
            return CompletableFuture.failedFuture(new IllegalStateException("The server is shutting down."));
        var search = new Search<>(candidates, probe, fence);
        ACTIVE.computeIfAbsent(server, ignored -> new ArrayDeque<>()).addLast(search);
        return search.result;
    }

    private static void tick(MinecraftServer server) {
        var queue = ACTIVE.get(server);
        if (queue == null) return;
        long start = System.nanoTime();
        for (int i = 0; i < PROBES_PER_TICK && !queue.isEmpty()
                && (i == 0 || System.nanoTime() - start < BUDGET_NANOS); i++) {
            var search = queue.removeFirst();
            search.advance(server.getTicks());
            if (!search.result.isDone()) queue.addLast(search);
        }
        if (queue.isEmpty()) ACTIVE.remove(server);
    }

    private static void cancel(MinecraftServer server) {
        var queue = ACTIVE.remove(server);
        if (queue != null) for (var search : queue)
            search.result.completeExceptionally(new IllegalStateException("The server is shutting down."));
    }

    private static final class Search<T> {
        final CompletableFuture<T> result = new CompletableFuture<>();
        private final Iterator<BlockPos> candidates;
        private final Function<BlockPos, Optional<T>> probe;
        private final Runnable fence;
        private long fencedAt = Long.MIN_VALUE;

        Search(Iterator<BlockPos> candidates, Function<BlockPos, Optional<T>> probe, Runnable fence) {
            this.candidates = candidates;
            this.probe = probe;
            this.fence = fence;
        }

        void advance(int tick) {
            if (result.isDone()) return;
            try {
                if (fencedAt != tick) {
                    fence.run();
                    fencedAt = tick;
                }
                if (!candidates.hasNext()) {
                    result.completeExceptionally(new IllegalStateException(EXHAUSTED));
                    return;
                }
                probe.apply(candidates.next()).ifPresent(result::complete);
            } catch (RuntimeException failure) {
                result.completeExceptionally(failure);
            }
        }
    }
}
