package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.PistonBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;

/** A native piston retraction queued outside ticking range must follow its logical source. */
public final class BlockEventQueueLifecycleGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void pendingPistonEventFollowsLogicalWindow(TestContext c) {
        if (skip(c, "pendingPistonEventFollowsLogicalWindow", "single", "verify")) return;
        ServerWorld world = flat(c);
        FrameState[] original = new FrameState[1];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        BlockPos piston = new BlockPos(192, 80, 192);
        ChunkPos chunk = new ChunkPos(piston);
        long[] waitStart = {0};
        run(c, List.of(
                once(() -> {
                    original[0] = state(world);
                    c.assertTrue(world.getPlayers().isEmpty() && world.getForcedChunks().isEmpty(),
                            "block-event regression owns an unoccupied source window");
                    installUnpoweredExtendedPiston(world, piston);
                    c.assertTrue(!world.shouldTickBlockPos(piston),
                            "the real source piston is loaded outside block-ticking range");
                    world.addSyncedBlockEvent(piston, Blocks.PISTON, 1, Direction.EAST.getId());
                    move[0] = engine(world).requestUnoccupied(world,
                            original[0].moved(ExactInteger.of(16384), ExactInteger.of(-16384), ExactInteger.ZERO));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "remote selection completes before reusing the physical piston slot");
                    installUnpoweredExtendedPiston(world, piston);
                    c.assertTrue(!world.shouldTickBlockPos(piston), "destination setup has not started ticking");
                    world.setChunkForced(chunk.x, chunk.z, true);
                }),
                until(() -> world.shouldTickBlockPos(piston)),
                once(() -> waitStart[0] = c.getTick()),
                until(() -> c.getTick() - waitStart[0] >= 5),
                once(() -> {
                    c.assertTrue(isExtendedPiston(world, piston),
                            "the queued source retraction must not fire in the unrelated destination's identical piston");
                    world.setChunkForced(chunk.x, chunk.z, false);
                    move[0] = engine(world).requestUnoccupied(world, original[0]);
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "return to the original logical piston window");
                    c.assertTrue(isExtendedPiston(world, piston), "the saved original piston is still extended before activation");
                    world.setChunkForced(chunk.x, chunk.z, true);
                    waitStart[0] = c.getTick();
                }),
                until(() -> {
                    boolean retracted = world.getBlockState(piston).isOf(Blocks.PISTON)
                            && !world.getBlockState(piston).get(PistonBlock.EXTENDED);
                    c.assertTrue(retracted || c.getTick() - waitStart[0] < 200,
                            "the preserved source event must execute the real native piston retraction on return");
                    return retracted;
                }),
                once(() -> {
                    world.setBlockState(piston, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                    world.setChunkForced(chunk.x, chunk.z, false);
                })
        ));
    }

    private static boolean isExtendedPiston(ServerWorld world, BlockPos piston) {
        var state = world.getBlockState(piston);
        return state.isOf(Blocks.PISTON) && state.get(PistonBlock.EXTENDED);
    }

    private static void installUnpoweredExtendedPiston(ServerWorld world, BlockPos piston) {
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        for (BlockPos pos : BlockPos.iterate(piston.add(-2, -1, -2), piston.add(2, 2, 2)))
            world.setBlockState(pos, Blocks.AIR.getDefaultState(), flags);
        // Native onBlockAdded sees a powered extended piston, so setup queues no retraction of its own.
        world.setBlockState(piston.west(), Blocks.REDSTONE_BLOCK.getDefaultState(), flags);
        world.setBlockState(piston, Blocks.PISTON.getDefaultState().with(PistonBlock.FACING, Direction.EAST)
                .with(PistonBlock.EXTENDED, true), flags);
        // No neighbor notification: the only retraction event is the explicit native queued source event.
        world.setBlockState(piston.west(), Blocks.AIR.getDefaultState(), flags);
    }
}
