package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.datafixers.util.Either;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WrapperProtoChunk;

/** Native cached FULL sky must reconcile incoming neighbor light without changing saved target geometry. */
public final class GenerationSkyLightRestoreGameTest implements FabricGameTest {
    private static final int CX = 19, CZ = 21;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genRestoredSkyRetainsNeighborLight(TestContext c) {
        if (skip(c, "genRestoredSkyRetainsNeighborLight", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightrestoresky"));
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    move[0] = engine(world).requestUnoccupied(world,
                            new FrameState(state(world).origin(), BigInteger.valueOf(488)));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "select empty sky fixture: " + move[0].join().message());
                    GenerationGameTest.generated(world, CX, CZ);
                    for (int z = CZ - 1; z <= CZ + 1; z++) for (int x = CX - 1; x <= CX + 1; x++)
                        for (var section : world.getChunk(x, z).getSectionArray())
                            c.assertTrue(section.isEmpty(), "sky fixture requires genuinely empty source columns");
                    for (int z = (CZ - 1) * 16; z < (CZ + 2) * 16; z++)
                        for (int x = (CX - 1) * 16; x < (CX + 2) * 16; x++) {
                            set(world, new BlockPos(x, 0, z), Blocks.STONE.getDefaultState());
                            set(world, new BlockPos(x, 112, z), Blocks.STONE.getDefaultState());
                        }
                    BlockState leaf = Blocks.OAK_LEAVES.getDefaultState().with(Properties.PERSISTENT, true);
                    set(world, pos(4, 66, 0), leaf);
                    set(world, pos(5, 66, 0), leaf);
                    set(world, pos(4, 66, 1), leaf);
                    // This real neighboring canopy keeps the target canopy section as a retained
                    // native halo during provider unload. Its opacity therefore remains part of
                    // the settled native oracle; an unallocated AIR fallback cannot bypass it.
                    set(world, pos(12, 66, -1), leaf);
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    var target = world.getChunk(CX, CZ);
                    var boundary = pos(4, 64, 0);
                    int before = world.getLightLevel(LightType.SKY, boundary);
                    c.assertTrue(before == 0, "closed native roof must make the observed boundary dark, actual=" + before);
                    BlockState[] geometry = geometry(target);
                    NbtCompound saved = ChunkSerializer.serialize(world, target), immutableInput = saved.copy();
                    c.assertTrue(saved.getString("Status").equals("minecraft:full") && saved.getBoolean("isLightOn"),
                            "fixture must capture real already-lit FULL data");

                    var provider = world.getChunkManager().getLightingProvider();
                    unload(provider, target.getPos());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    // Only a NORTH-neighbor roof cell changes. Every target block remains exactly
                    // as saved, while native north-column skylight propagates into its retained halo.
                    set(world, pos(4, 112, -1), Blocks.AIR.getDefaultState());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    int expectedBoundary = world.getLightLevel(LightType.SKY, boundary);
                    int incoming = world.getLightLevel(LightType.SKY, pos(4, 64, -1));
                    c.assertTrue(expectedBoundary > before && incoming > expectedBoundary,
                            "opening the real north roof must establish incoming sky: before=" + before
                                    + ", incoming=" + incoming + ", boundary=" + expectedBoundary);
                    LightField expected = LightField.capture(world);
                    assertGeometry(c, target, geometry);

                    var decoded = ChunkSerializer.deserialize(world, world.getPointOfInterestStorage(), target.getPos(), saved.copy());
                    c.assertTrue(decoded instanceof WrapperProtoChunk && ((WrapperProtoChunk) decoded).getWrappedChunk().isLightOn(),
                            "saved sky must follow the native already-lit FULL decoder path");
                    assertGeometry(c, decoded, geometry);
                    Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter =
                            chunk -> CompletableFuture.completedFuture(Either.left(chunk));
                    var templates = world.getServer().getStructureTemplateManager();
                    var future = ChunkStatus.INITIALIZE_LIGHT.runLoadTask(world, templates, provider, converter, decoded)
                            .thenCompose(result -> ChunkStatus.LIGHT.runLoadTask(world, templates, provider, converter, result.left().orElseThrow()));
                    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
                    world.getServer().runTasks(() -> {
                        if (future.isDone()) return true;
                        if (System.nanoTime() > deadline) throw new IllegalStateException("Native FULL sky restoration timed out");
                        provider.tick(); world.getChunkManager().executeQueuedTasks(); return future.isDone();
                    });
                    future.join();
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    assertGeometry(c, target, geometry);
                    c.assertTrue(saved.equals(immutableInput), "native FULL sky restoration changed saved input");
                    expected.assertEqual(c, world);
                })));
    }

    private static BlockPos pos(int x, int y, int z) { return new BlockPos(CX * 16 + x, y, CZ * 16 + z); }
    private static void set(ServerWorld world, BlockPos pos, BlockState state) {
        world.setBlockState(pos, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    private static BlockState[] geometry(Chunk chunk) {
        BlockState[] result = new BlockState[chunk.getHeight() * 256];
        var pos = new BlockPos.Mutable(); int i = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            result[i++] = chunk.getBlockState(pos.set(CX * 16 + x, y, CZ * 16 + z));
        return result;
    }

    private static void assertGeometry(TestContext c, Chunk chunk, BlockState[] expected) {
        var pos = new BlockPos.Mutable(); int i = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            c.assertTrue(chunk.getBlockState(pos.set(CX * 16 + x, y, CZ * 16 + z)) == expected[i++],
                    "native FULL sky restoration changed target geometry at " + pos);
    }

    private record LightField(int bottom, int top, byte[][] values) {
        static LightField capture(ServerWorld world) {
            var provider = world.getChunkManager().getLightingProvider();
            int bottom = provider.getBottomY() * 16, top = provider.getTopY() * 16;
            byte[][] values = new byte[LightType.values().length][(top - bottom) * 256];
            var pos = new BlockPos.Mutable();
            for (LightType type : LightType.values()) {
                int i = 0;
                for (int y = bottom; y < top; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                    values[type.ordinal()][i++] = (byte)provider.get(type).getLightLevel(pos.set(CX * 16 + x, y, CZ * 16 + z));
            }
            return new LightField(bottom, top, values);
        }

        void assertEqual(TestContext c, ServerWorld world) {
            var provider = world.getChunkManager().getLightingProvider();
            var pos = new BlockPos.Mutable();
            for (LightType type : LightType.values()) {
                int i = 0;
                for (int y = bottom; y < top; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int expected = values[type.ordinal()][i++];
                    int actual = provider.get(type).getLightLevel(pos.set(CX * 16 + x, y, CZ * 16 + z));
                    c.assertTrue(actual == expected, "native cached FULL lost settled incoming " + type + " at " + pos
                            + ": expected=" + expected + ", actual=" + actual);
                }
            }
        }
    }

    private static void unload(ServerLightingProvider provider, ChunkPos pos) {
        try {
            var method = ServerLightingProvider.class.getDeclaredMethod("updateChunkStatus", ChunkPos.class);
            method.setAccessible(true); method.invoke(provider, pos);
        } catch (IllegalAccessException | NoSuchMethodException failure) { throw new IllegalStateException(failure); }
        catch (InvocationTargetException failure) { throw new IllegalStateException(failure.getCause()); }
    }
}
