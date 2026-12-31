package dev.kyoki.unbound.gametest;

import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;

/** Inspect accepted delta writes during a synchronous private replay. No live tick information is used. */
public final class DeltaReplay {
    private DeltaReplay() { }
    private record Capture(ChunkPos column, Map<BlockPos, BlockState> accepted) { }
    private static final ThreadLocal<Capture> ACTIVE = new ThreadLocal<>();

    public static void record(Chunk chunk, int x, int y, int z, BlockState state) {
        var capture = ACTIVE.get();
        if (capture == null || !chunk.getPos().equals(capture.column())) return;
        var at = new BlockPos(x, y, z);
        if (capture.accepted().put(at, state) != null) throw new AssertionError("Duplicate delta publication at " + at);
    }

    static Map<BlockPos, BlockState> replay(ServerWorld world, int x, int z) {
        if (ACTIVE.get() != null) throw new IllegalStateException("Nested delta replay");
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var capture = new Capture(new ChunkPos(x, z), new HashMap<>());
        ACTIVE.set(capture);
        try {
            generator.unpublishedGeometry(RebaseHarness.state(world), capture.column(), world);
            return Map.copyOf(capture.accepted());
        } finally {
            ACTIVE.remove();
        }
    }
}
