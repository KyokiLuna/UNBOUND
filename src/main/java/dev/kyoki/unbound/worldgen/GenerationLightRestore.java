package dev.kyoki.unbound.worldgen;

import java.util.function.Supplier;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.LightStorage;

/** Reconcile restored boundaries using actual native neighbor light and the currently installed geometry. */
public final class GenerationLightRestore {
    private static final ThreadLocal<Boolean> LOADING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Runnable> EDGE_TASK = new ThreadLocal<>();
    private static final Direction[] FACES = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final long SOURCE_FLAG = ChunkLightProvider.class_8531.method_51573(0, false)
            ^ ChunkLightProvider.class_8531.packWithAllDirectionsSet(0);
    private GenerationLightRestore() { }

    public static boolean loading() { return LOADING.get(); }

    /** Captured before the native load task schedules work; loading must retain saved edited/slab light. */
    public static <T> T load(GenerationContext context, Supplier<T> nativeTask) {
        boolean previous = LOADING.get();
        LOADING.set(true);
        try { return context.call(nativeTask); }
        finally { if (previous) LOADING.set(true); else LOADING.remove(); }
    }

    /** The existing ServerLightingProvider PRE_UPDATE task retains native thread and per-chunk queue ordering. */
    public static Runnable edgeTask(Runnable nativeTask) {
        Runnable task = EDGE_TASK.get();
        return task == null ? nativeTask : task;
    }

    public static void reconcileEdges(LightingProvider lighting, Chunk target) {
        var bounds = new Bounds(target.getPos(), target.getBottomSectionCoord(), target.getTopSectionCoord());
        Runnable work = () -> reconcileEdgesOnLightThread(lighting, bounds);
        enqueuePreUpdate(lighting, bounds.chunk(), bounds.bottom() * 16, work);
    }

    /** A correct fresh interior can stop source propagation before a stale neighbor's boundary. */
    public static void reconcileProjectedBlockLight(LightingProvider lighting, Chunk target) {
        var bounds = new Bounds(target.getPos(), target.getBottomSectionCoord(), target.getTopSectionCoord());
        enqueuePreUpdate(lighting, bounds.chunk(), target.getBottomY(),
                () -> reconcileEdgesOnLightThread(lighting, bounds, false));
    }

    private static void enqueuePreUpdate(LightingProvider lighting, net.minecraft.util.math.ChunkPos chunk, int y, Runnable work) {
        if (!(lighting instanceof ServerLightingProvider)) { work.run(); return; }
        Runnable previous = EDGE_TASK.get();
        EDGE_TASK.set(work);
        try { lighting.checkBlock(new BlockPos(chunk.getStartX(), y, chunk.getStartZ())); }
        finally { if (previous == null) EDGE_TASK.remove(); else EDGE_TASK.set(previous); }
    }

    /** A standalone native provider has no executor; callers must otherwise use reconcileEdges. Returns queued SKY edges. */
    public static int reconcileEdgesOnLightThread(LightingProvider lighting, Chunk target) {
        return reconcileEdgesOnLightThread(lighting,
                new Bounds(target.getPos(), target.getBottomSectionCoord(), target.getTopSectionCoord()));
    }

    private static int reconcileEdgesOnLightThread(LightingProvider lighting, Bounds bounds) {
        return reconcileEdgesOnLightThread(lighting, bounds, true);
    }

    private static int reconcileEdgesOnLightThread(LightingProvider lighting, Bounds bounds, boolean restoreSky) {
        var block = lighting.get(LightType.BLOCK);
        var blockEngine = block instanceof ChunkLightProvider<?, ?> provider ? provider : null;
        // Native checks/increases precede queued-array installation. Finish that BLOCK
        // batch first, so checks read the installed imports and no later target import
        // overwrites their repair. This PRE callback is outside the engine update loop.
        // One update leaves queued, unallocated sections parked for their native owner.
        if (blockEngine != null) blockEngine.doLightUpdates();
        var sky = restoreSky && lighting.get(LightType.SKY) instanceof ChunkLightProvider<?, ?> provider ? provider : null;
        var chunk = bounds.chunk();
        if (blockEngine != null) {
            // LIGHT, including cached LIGHT, waits for the 3x3 INITIALIZE_LIGHT
            // neighborhood. Enable its real sources before any boundary decreases;
            // fresh initialized columns otherwise still report zero emission.
            // Halo-only storage has no owner to retire an enabled column, so skip it.
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
                for (int section = bounds.bottom(); section < bounds.top(); section++)
                    if (blockEngine.getStatus(ChunkSectionPos.asLong(chunk.x + dx, section, chunk.z + dz)) == LightStorage.Status.LIGHT_AND_DATA) {
                        blockEngine.propagateLight(new net.minecraft.util.math.ChunkPos(chunk.x + dx, chunk.z + dz));
                        break;
                    }
        }
        var position = new BlockPos.Mutable();
        var source = new BlockPos.Mutable();
        int skyEdges = 0;
        for (int section = bounds.bottom(); section < bounds.top(); section++) {
            ChunkNibbleArray current = block.getLightSection(ChunkSectionPos.from(chunk, section));
            boolean skyReady = sky != null && sky.getStatus(ChunkSectionPos.from(chunk, section).asLong()) != LightStorage.Status.EMPTY;
            for (Direction face : FACES) {
                var neighborSection = ChunkSectionPos.from(chunk.x + face.getOffsetX(), section, chunk.z + face.getOffsetZ());
                ChunkNibbleArray neighbor = block.getLightSection(neighborSection);
                boolean skyNeighbor = skyReady && sky.getStatus(ChunkSectionPos.asLong(chunk.x + face.getOffsetX(), section, chunk.z + face.getOffsetZ())) != LightStorage.Status.EMPTY;
                if (current == null && neighbor == null && !skyNeighbor) continue;
                for (int y = 0; y < 16; y++) for (int along = 0; along < 16; along++) {
                    int x = face == Direction.WEST ? 0 : face == Direction.EAST ? 15 : along;
                    int z = face == Direction.NORTH ? 0 : face == Direction.SOUTH ? 15 : along;
                    int nx = face == Direction.WEST ? 15 : face == Direction.EAST ? 0 : along;
                    int nz = face == Direction.NORTH ? 15 : face == Direction.SOUTH ? 0 : along;
                    int own = current == null ? 0 : current.get(x, y, z);
                    int incoming = neighbor == null ? 0 : neighbor.get(nx, y, nz);
                    position.set(chunk.getStartX() + x, section * 16 + y, chunk.getStartZ() + z);
                    if (own > 0 || incoming > 1) block.checkBlock(position);
                    if (!skyNeighbor) continue;
                    source.set(position.getX() + face.getOffsetX(), position.getY(), position.getZ() + face.getOffsetZ());
                    incoming = sky.getLightLevel(source);
                    if (incoming <= sky.getLightLevel(position) + 1) continue;
                    // Native SKY.checkBlock also rebuilds the column's direct-sky sources from its heightmap,
                    // which cannot see an excluded slab roof. Queue only the native directional increase instead.
                    // The source flag brings an allocated but hidden stale nibble up to its already-effective level
                    // (SkyLightStorage's upper-column override may return 15 despite an existing raw value of 14).
                    long flags = ChunkLightProvider.class_8531.method_51579(incoming, false, face.getOpposite()) | SOURCE_FLAG;
                    sky.method_51566(source.asLong(), flags);
                    skyEdges++;
                }
            }
        }
        return skyEdges;
    }

    private record Bounds(net.minecraft.util.math.ChunkPos chunk, int bottom, int top) { }
}
