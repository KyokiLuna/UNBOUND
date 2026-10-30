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

/** Reconcile cached block-light boundaries against loaded native geometry after section data has been restored. */
public final class GenerationLightRestore {
    private static final ThreadLocal<Boolean> LOADING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<BlockPos> BLOCK_CHECK = new ThreadLocal<>();
    private static final Direction[] FACES = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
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
    public static Runnable blockTask(LightingProvider lighting, Runnable nativeTask) {
        BlockPos pos = BLOCK_CHECK.get();
        return pos == null ? nativeTask : () -> lighting.get(LightType.BLOCK).checkBlock(pos);
    }

    public static void reconcileBlockEdges(LightingProvider lighting, Chunk target) {
        var block = lighting.get(LightType.BLOCK);
        var chunk = target.getPos();
        var position = new BlockPos.Mutable();
        for (int section = target.getBottomSectionCoord(); section < target.getTopSectionCoord(); section++) {
            ChunkNibbleArray current = block.getLightSection(ChunkSectionPos.from(chunk, section));
            for (Direction face : FACES) {
                ChunkNibbleArray neighbor = block.getLightSection(ChunkSectionPos.from(chunk.x + face.getOffsetX(), section, chunk.z + face.getOffsetZ()));
                if (current == null && neighbor == null) continue;
                for (int y = 0; y < 16; y++) for (int along = 0; along < 16; along++) {
                    int x = face == Direction.WEST ? 0 : face == Direction.EAST ? 15 : along;
                    int z = face == Direction.NORTH ? 0 : face == Direction.SOUTH ? 15 : along;
                    int nx = face == Direction.WEST ? 15 : face == Direction.EAST ? 0 : along;
                    int nz = face == Direction.NORTH ? 15 : face == Direction.SOUTH ? 0 : along;
                    int own = current == null ? 0 : current.get(x, y, z);
                    int incoming = neighbor == null ? 0 : neighbor.get(nx, y, nz);
                    if (own == 0 && incoming <= 1) continue;
                    position.set(chunk.getStartX() + x, section * 16 + y, chunk.getStartZ() + z);
                    checkBlock(lighting, position);
                }
            }
        }
    }

    private static void checkBlock(LightingProvider lighting, BlockPos pos) {
        if (!(lighting instanceof ServerLightingProvider)) {
            // A standalone native provider, such as the canonical source solve, runs on its caller's thread.
            lighting.get(LightType.BLOCK).checkBlock(pos);
            return;
        }
        BlockPos previous = BLOCK_CHECK.get();
        BLOCK_CHECK.set(pos.toImmutable());
        try { lighting.checkBlock(pos); }
        finally { if (previous == null) BLOCK_CHECK.remove(); else BLOCK_CHECK.set(previous); }
    }
}
