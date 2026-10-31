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

/** Replays the original baseline sequence through both retained cached-light failures. */
public final class NetherCachedLightGameTest implements FabricGameTest {
    private static final int AX = 1028, AZ = 1018;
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
                            "pair200 target chunks must not already be resident");
                    previous[0] = a.getChunkManager().threadedAnvilChunkStorage.getNbt(new ChunkPos(AX, AZ));
                    previous[1] = b.getChunkManager().threadedAnvilChunkStorage.getNbt(new ChunkPos(BX, BZ));
                }),
                until(() -> previous[0].isDone() && previous[1].isDone()),
                once(() -> c.assertTrue(previous[0].join().isEmpty() && previous[1].join().isEmpty(),
                        "pair200 target chunks must be absent from both real logical storage routes")),
                // Ordinals 200/474 are execution indices 67/70 in the original 1,000-sample grouping.
                AllDimensionsGameTest.compareFresh(c, a, b, "nether", 1000, false, 71)));
    }
}
