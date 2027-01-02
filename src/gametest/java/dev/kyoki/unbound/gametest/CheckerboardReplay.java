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
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.chunk.light.LightingProvider;

/** Test-only, process-independent comparison of two FULL columns before save and on restart.
 * The observation file is never a generation or storage input. */
final class CheckerboardReplay {
    private CheckerboardReplay() { }

    static void capture(ServerWorld world, Path marker, Chunk west, Chunk east, boolean reopened) {
        GenerationLightBarrier.awaitNeighborhood(world, -1, 0);
        GenerationLightBarrier.awaitNeighborhood(world, 0, 0);
        var states = new LinkedHashMap<BlockState, Integer>();
        var cursor = new BlockPos.Mutable();
        var observed = new byte[2 * 256 * world.getHeight()];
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
                        int sky = world.getLightLevel(LightType.SKY, cursor);
                        observed[samples] = (byte) world.getLightLevel(LightType.BLOCK, cursor);
                        out.writeByte(sky * 16 + observed[samples]);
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
        checkBlockLight(world, observed);
        System.out.println((reopened ? "UNBOUND_BOARD_REPLAY steps=8" : "UNBOUND_BOARD_BEFORE_SAVE")
                + " samples=" + samples + " states=" + states.size());
    }

    // Compare the original observation, even if the same error survives both lifetimes.
    // A source reaches at most 14 blocks. Read one halo without creating or ticketing
    // any additional chunks. No imported arrays or callbacks into live light storage.
    private static void checkBlockLight(ServerWorld world, byte[] observed) {
        var columns = new LinkedHashMap<Long, Chunk>();
        for (int z = -1; z <= 1; z++) for (int x = -2; x <= 1; x++) {
            var view = world.getChunkManager().getChunk(x, z);
            if (view instanceof WrapperProtoChunk wrapper) view = wrapper.getWrappedChunk();
            if (!(view instanceof Chunk chunk) || !chunk.getStatus().isAtLeast(ChunkStatus.INITIALIZE_LIGHT)
                    || !chunk.getPos().equals(new ChunkPos(x, z)))
                throw new AssertionError("Missing initialized checkerboard light geometry at " + x + "," + z);
            columns.put(chunk.getPos().toLong(), chunk);
        }
        var reference = new LightingProvider(new ChunkProvider() {
            @Override public Chunk getChunk(int x, int z) { return columns.get(ChunkPos.toLong(x, z)); }
            @Override public BlockView getWorld() { return world; }
        }, true, false);
        for (var chunk : columns.values()) {
            for (int i = 0; i < chunk.countVerticalSections(); i++)
                if (!chunk.getSection(i).isEmpty())
                    reference.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(i)), false);
        }
        for (var chunk : columns.values()) reference.propagateLight(chunk.getPos());
        while (reference.hasUpdates()) reference.doLightUpdates();
        var light = reference.get(LightType.BLOCK);
        var cursor = new BlockPos.Mutable();
        int index = 0, differences = 0;
        String first = null;
        for (int x0 = -16; x0 <= 0; x0 += 16) for (int y = world.getBottomY(); y < world.getTopY(); y++)
            for (int z = 0; z < 16; z++) for (int x = x0; x < x0 + 16; x++) {
                int expected = light.getLightLevel(cursor.set(x, y, z));
                int actual = observed[index++];
                if (expected == actual) continue;
                if (differences++ == 0) first = cursor.toShortString() + " observed " + actual + " expected " + expected;
            }
        if (differences != 0) throw new AssertionError("Checkerboard BLOCK differences " + differences + ", first " + first);
        System.out.println("UNBOUND_BOARD_BLOCK_ORACLE columns=" + columns.size() + " samples=" + index);
    }
}
