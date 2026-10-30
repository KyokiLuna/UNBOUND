package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.ServerTask;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkNibbleArray;

/** A controlled native worker proves snapshots wait for post-FULL lighting instead of reading stale arrays. */
public final class GenerationLightBarrierGameTest implements FabricGameTest {
    private static final int CX = 17, CZ = 23, Y = 200;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genSnapshotAwaitsNativeLight(TestContext c) {
        if (skip(c, "genSnapshotAwaitsNativeLight", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightbarrier"));
        var at = new BlockPos(CX * 16 + 8, Y, CZ * 16 + 8);
        var entered = new CompletableFuture<Void>();
        var release = new CountDownLatch(1);
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    GenerationGameTest.generated(world, CX, CZ);
                    world.setBlockState(at, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                    world.setBlockState(at.east(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(world.getLightLevel(LightType.BLOCK, at) == 0 && world.getLightLevel(LightType.BLOCK, at.east()) == 0,
                            "native fixture must initially have no block light");
                    GenerationLightBarrier.beforeUpdates(world, CX, CZ, () -> {
                        entered.complete(null);
                        try {
                            if (!release.await(30, TimeUnit.SECONDS)) throw new IllegalStateException("Native test light hold was not released");
                        } catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new IllegalStateException(failure); }
                    });
                }),
                until(() -> {
                    world.getChunkManager().getLightingProvider().tick();
                    return entered.isDone();
                }),
                once(() -> {
                    try {
                        world.setBlockState(at, Blocks.GLOWSTONE.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                        c.assertTrue(world.getBlockState(at).isOf(Blocks.GLOWSTONE), "the real block mutation must precede its queued native light update");
                        c.assertTrue(world.getLightLevel(LightType.BLOCK, at) == 0, "held native worker must expose a real stale light nibble");
                        // Queue an explicit server task: old immediate snapshots never pump it. A
                        // correct native future pump releases the worker and awaits its actual POST.
                        world.getServer().send(new ServerTask(world.getServer().getTicks(), release::countDown));
                        NbtCompound snapshot = GenerationGameTest.generated(world, CX, CZ);
                        c.assertTrue(blockLight(snapshot, 8, Y, 8) == 15 && blockLight(snapshot, 9, Y, 8) == 14,
                                "FULL snapshot captured stale native light: source=" + blockLight(snapshot, 8, Y, 8)
                                        + " neighbor=" + blockLight(snapshot, 9, Y, 8));
                        c.assertTrue(release.getCount() == 0, "snapshot returned before its native lighting dependency was released");
                    } finally { release.countDown(); }
                })));
    }

    private static int blockLight(NbtCompound chunk, int x, int y, int z) {
        for (NbtElement value : chunk.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound) value;
            if (section.getByte("Y") != Math.floorDiv(y, 16)) continue;
            byte[] data = section.getByteArray("BlockLight");
            return data.length == 0 ? 0 : new ChunkNibbleArray(data).get(x, Math.floorMod(y, 16), z);
        }
        return 0;
    }
}
