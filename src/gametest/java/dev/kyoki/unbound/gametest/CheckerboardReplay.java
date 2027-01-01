package dev.kyoki.unbound.gametest;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.zip.GZIPOutputStream;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;

/** Test-only, process-independent comparison of two FULL columns before save and on restart.
 * The observation file is never a generation or storage input. */
final class CheckerboardReplay {
    private CheckerboardReplay() { }

    static void capture(ServerWorld world, Path marker, Chunk west, Chunk east, boolean reopened) {
        GenerationLightBarrier.awaitNeighborhood(world, -1, 0);
        GenerationLightBarrier.awaitNeighborhood(world, 0, 0);
        var states = new LinkedHashMap<BlockState, Integer>();
        var cursor = new BlockPos.Mutable();
        int samples = 0;
        var path = marker.resolveSibling(reopened ? "checkerboard-reopened.gz" : "checkerboard-saved.gz");
        try (var out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(path))))) {
            for (var chunk : new Chunk[]{west, east}) {
                int x0 = chunk.getPos().getStartX();
                int z0 = chunk.getPos().getStartZ();
                out.writeInt(x0);
                out.writeInt(z0);
                out.writeInt(world.getBottomY());
                out.writeInt(world.getTopY());
                for (int y = world.getBottomY(); y < world.getTopY(); y++) {
                    for (int z = z0; z < z0 + 16; z++) for (int x = x0; x < x0 + 16; x++) {
                        cursor.set(x, y, z);
                        var state = chunk.getBlockState(cursor);
                        out.writeInt(states.computeIfAbsent(state, ignored -> states.size()));
                        out.writeByte(world.getLightLevel(LightType.SKY, cursor) * 16 + world.getLightLevel(LightType.BLOCK, cursor));
                        if (((x | y | z) & 3) == 0)
                            out.writeUTF(chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2).getKey().orElseThrow().getValue().toString());
                        samples++;
                    }
                }
            }
            for (var state : states.keySet()) out.writeUTF(state.toString());
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        System.out.println((reopened ? "UNBOUND_BOARD_REPLAY steps=8" : "UNBOUND_BOARD_BEFORE_SAVE")
                + " samples=" + samples + " states=" + states.size());
    }
}
