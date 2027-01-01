package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.PointOfInterestCaches;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ChunkLevels;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.poi.PointOfInterestSet;

/** Prepare vanilla's portal search footprint without synchronously waiting on terrain.
 * The native portal forcer still performs the authoritative POI search and selection. */
public final class PortalPreload {
    private static final int MAX_PENDING = 16;
    private static final int COLUMNS_PER_TICK = 64;
    private static final long BUDGET_NANOS = 3_000_000L;
    private static final int LEVEL = ChunkLevels.getLevelFromStatus(ChunkStatus.EMPTY);
    private static final ChunkTicketType<UUID> LOAD = ChunkTicketType.create("unbound_portal_poi", UUID::compareTo);
    private static final Map<MinecraftServer, PortalPreload> ACTIVE = new IdentityHashMap<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var work = ACTIVE.get(server);
            if (work != null) work.tick(server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            var work = ACTIVE.remove(server);
            if (work == null) return;
            for (var load : work.pending) load.search.release(load.pos);
            for (var search : work.queue)
                search.result.completeExceptionally(new IllegalStateException("The server is shutting down."));
        });
    }

    private final ArrayDeque<Search> queue = new ArrayDeque<>();
    private final ArrayList<Load> pending = new ArrayList<>(MAX_PENDING);
    private record Load(Search search, ChunkPos pos, CompletableFuture<?> ready) { }

    private PortalPreload() { }

    public static CompletableFuture<Void> prepare(ServerWorld world, BlockPos center, boolean nether, Runnable fence) {
        var server = world.getServer();
        if (!server.isOnThread()) throw new IllegalStateException("Portal preload requires the server thread");
        if (!server.isRunning() || server.isStopped())
            return CompletableFuture.failedFuture(new IllegalStateException("The server is shutting down."));
        var search = new Search(world, new ChunkPos(center), nether ? 1 : 8, fence);
        ACTIVE.computeIfAbsent(server, ignored -> new PortalPreload()).queue.addLast(search);
        return search.result;
    }

    private void tick(MinecraftServer server) {
        long start = System.nanoTime();
        // Check every outstanding owner even when all slots are occupied.
        for (var it = pending.iterator(); it.hasNext();) {
            var load = it.next();
            var search = load.search;
            try {
                if (!search.result.isDone()) {
                    search.fence.run();
                    if (!load.ready.isDone()) continue;
                    load.ready.join();
                    search.cache.unbound$completedPreload(load.pos.toLong());
                }
            } catch (RuntimeException failure) {
                search.result.completeExceptionally(failure);
            }
            search.release(load.pos);
            it.remove();
        }
        int idle = 0;
        for (int i = 0; i < COLUMNS_PER_TICK && idle < queue.size() && pending.size() < MAX_PENDING
                && (i == 0 || System.nanoTime() - start < BUDGET_NANOS); i++) {
            var search = queue.removeFirst();
            if (search.result.isDone()) continue;
            try {
                search.fence.run();
                if (search.columns.hasNext()) {
                    idle = 0;
                    search.advance(pending);
                } else if (search.loading == 0) {
                    search.result.complete(null);
                } else {
                    idle++;
                }
            } catch (RuntimeException failure) {
                search.result.completeExceptionally(failure);
            }
            if (!search.result.isDone()) queue.addLast(search);
        }
        if (queue.isEmpty() && pending.isEmpty()) ACTIVE.remove(server);
    }

    private static final class Search {
        final CompletableFuture<Void> result = new CompletableFuture<>();
        final UUID owner = UUID.randomUUID();
        final ServerWorld world;
        final ChunkPos center;
        final int radius;
        final Runnable fence;
        final PointOfInterestCaches.Access cache;
        final Iterator<ChunkPos> columns;
        int loading;

        Search(ServerWorld world, ChunkPos center, int radius, Runnable fence) {
            this.world = world;
            this.center = center;
            this.radius = radius;
            this.fence = fence;
            cache = (PointOfInterestCaches.Access) world.getPointOfInterestStorage();
            columns = ChunkPos.stream(center, radius + 1).iterator();
        }

        void advance(ArrayList<Load> pending) {
            var pos = columns.next();
            var storage = world.getPointOfInterestStorage();
            // getInSquare reads one more ring of POI columns. Reading one section
            // brings in that whole column, but must never request fringe terrain.
            int bottom = world.getBottomSectionCoord();
            if (Math.abs(pos.x - center.x) > radius || Math.abs(pos.z - center.z) > radius) {
                storage.get(ChunkSectionPos.asLong(pos.x, bottom, pos.z));
                return;
            }
            if (cache.unbound$preloaded(pos.toLong())) return;
            for (int y = bottom; y < world.getTopSectionCoord(); y++) {
                if (storage.get(ChunkSectionPos.asLong(pos.x, y, pos.z)).map(PointOfInterestSet::isValid).orElse(false))
                    continue;
                var chunks = world.getChunkManager();
                chunks.threadedAnvilChunkStorage.getTicketManager().addTicketWithLevel(LOAD, pos, LEVEL, owner);
                loading++;
                try {
                    var ready = chunks.getChunkFuture(pos.x, pos.z, ChunkStatus.EMPTY, true)
                            .thenApply(value -> value.left().orElseThrow(() ->
                                    new IllegalStateException("Portal search chunk unloaded: " + pos)));
                    pending.add(new Load(this, pos, ready));
                } catch (RuntimeException failure) {
                    release(pos);
                    throw failure;
                }
                return;
            }
        }

        void release(ChunkPos pos) {
            world.getChunkManager().threadedAnvilChunkStorage.getTicketManager()
                    .removeTicketWithLevel(LOAD, pos, LEVEL, owner);
            loading--;
        }
    }
}
