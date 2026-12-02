package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.ChunkPos;

/** Replays the original baseline prefix through the retained enclosed-source failure. */
public final class NetherCachedLightGameTest implements FabricGameTest {
    private static final int AX = 1027, AZ = 1016;
    private static final int BX = AX - FrameConstants.SECTOR_CHUNKS, BZ = AZ + FrameConstants.SECTOR_CHUNKS;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genNetherCachedLightSequenceReplay(TestContext c) {
        if (skip(c, "genNetherCachedLightSequenceReplay", "single")) return;
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("test5nethera"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("test5netherb"));
        FrameState targetA = new FrameState(new SimulationOrigin(state(a).space(), ExactInteger.ZERO, ExactInteger.ZERO), ExactInteger.ZERO);
        FrameState targetB = new FrameState(new SimulationOrigin(state(b).space(), ExactInteger.ONE, ExactInteger.ONE.negate()), ExactInteger.ZERO);
        CompletableFuture<RebaseEngine.Result>[] moved = new CompletableFuture[2];
        CompletableFuture<Optional<NbtCompound>>[] previous = new CompletableFuture[2];
        run(c, List.of(
                once(() -> {
                    calm(a.getServer());
                    moved[0] = engine(a).requestUnoccupied(a, targetA);
                    moved[1] = engine(b).requestUnoccupied(b, targetB);
                }),
                until(() -> moved[0].isDone() && moved[1].isDone()),
                once(() -> {
                    c.assertTrue(moved[0].join().ok() && moved[1].join().ok(), "both replay frames select successfully");
                    c.assertTrue(state(a).equals(targetA) && state(b).equals(targetB), "both replay frames are actually committed");
                    c.assertTrue(a.getChunkManager().getWorldChunk(AX, AZ) == null && b.getChunkManager().getWorldChunk(BX, BZ) == null,
                            "pair146 target chunks must not already be resident");
                    previous[0] = a.getChunkManager().threadedAnvilChunkStorage.getNbt(new ChunkPos(AX, AZ));
                    previous[1] = b.getChunkManager().threadedAnvilChunkStorage.getNbt(new ChunkPos(BX, BZ));
                }),
                until(() -> previous[0].isDone() && previous[1].isDone()),
                once(() -> c.assertTrue(previous[0].join().isEmpty() && previous[1].join().isEmpty(),
                        "pair146 target chunks must be absent from both real logical storage routes")),
                // Keep the original 0/98/146 path and the newly reproduced ordinal 4 in the same batch order.
                compareNeighbors(c, AllDimensionsGameTest.compareFresh(c, a, b, "nether", 1000, false, 64), a, b)));
    }

    private static Step compareNeighbors(TestContext c, Step comparison, ServerWorld a, ServerWorld b) {
        boolean[] checked = {false};
        return () -> {
            try {
                boolean complete = comparison.run();
                if (!checked[0] && a.getChunkManager().getWorldChunk(AX, AZ) != null
                        && b.getChunkManager().getWorldChunk(BX, BZ) != null) {
                    GenerationLightBarrier.awaitNeighborhood(a, AX, AZ);
                    GenerationLightBarrier.awaitNeighborhood(b, BX, BZ);
                    // Observe existing neighbors without running more post-processing.
                    for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
                        GenerationGameTest.compare(c, existing(a, AX + dx, AZ + dz), existing(b, BX + dx, BZ + dz),
                                "pair146 existing neighbor " + dx + "," + dz);
                    checked[0] = true;
                }
                if (complete) c.assertTrue(checked[0], "all nine existing FULL neighbors were compared");
                return complete;
            }
            catch (Exception | Error failure) {
                try { capture(a, AX, AZ); capture(b, BX, BZ); }
                catch (Exception diagnostic) { failure.addSuppressed(diagnostic); }
                throw failure;
            }
        };
    }

    private static NbtCompound existing(ServerWorld world, int x, int z) {
        var chunk = world.getChunkManager().getWorldChunk(x, z);
        if (chunk == null) throw new IllegalStateException("Missing retained FULL neighbor at " + x + "," + z);
        var nbt = net.minecraft.world.ChunkSerializer.serialize(world, chunk);
        dev.kyoki.unbound.state.PositionShifter.shiftChunk(nbt, -x * 16, -z * 16);
        nbt.remove("LastUpdate"); nbt.remove("InhabitedTime");
        return nbt;
    }

    /** Read existing chunks only, after the failed strict snapshot; never generate or relight. */
    static void capture(ServerWorld world, int cx, int cz) throws Exception {
        var directory = java.nio.file.Path.of("generation-diffs", "neighbors-" + cx + "," + cz, world.getRegistryKey().getValue().getPath());
        if (java.nio.file.Files.exists(directory.resolve("facts.txt"))) return;
        java.nio.file.Files.createDirectories(directory);
        var facts = new StringBuilder();
        var present = new java.util.HashMap<Long, net.minecraft.world.chunk.WorldChunk>();
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            var chunk = world.getChunkManager().getWorldChunk(cx + dx, cz + dz);
            facts.append(dx).append(',').append(dz).append(": ").append(chunk == null ? "absent" : chunk.getStatus() + " lightOn=" + chunk.isLightOn()).append('\n');
            if (chunk != null) {
                present.put(chunk.getPos().toLong(), chunk);
                java.nio.file.Files.writeString(directory.resolve(dx + "," + dz + ".snbt"),
                        net.minecraft.world.ChunkSerializer.serialize(world, chunk).toString());
            }
        }
        var finished = new CompletableFuture<Void>();
        GenerationLightBarrier.beforeUpdates(world, cx, cz, () -> {
            try {
                var block = world.getChunkManager().getLightingProvider().get(net.minecraft.world.LightType.BLOCK);
                var read = net.minecraft.world.chunk.light.ChunkLightProvider.class.getDeclaredMethod("getStateForLighting", net.minecraft.util.math.BlockPos.class);
                read.setAccessible(true);
                var source = new net.minecraft.util.math.BlockPos(cx * 16 + 20, 103, cz * 16 + 17);
                var points = new java.util.ArrayList<net.minecraft.util.math.BlockPos>();
                points.add(source);
                for (var face : net.minecraft.util.math.Direction.values()) points.add(source.offset(face));
                for (var point : points) {
                    var actual = present.get(ChunkPos.toLong(point.getX() >> 4, point.getZ() >> 4));
                    facts.append(point).append(" world=").append(actual == null ? "absent" : actual.getBlockState(point))
                            .append(" native=").append(read.invoke(block, point)).append(" BLOCK=").append(block.getLightLevel(point)).append('\n');
                }
                finished.complete(null);
            } catch (Exception problem) { finished.completeExceptionally(problem); }
        });
        GenerationLightBarrier.awaitNeighborhood(world, cx, cz);
        finished.join();
        java.nio.file.Files.writeString(directory.resolve("facts.txt"), facts);
    }
}
