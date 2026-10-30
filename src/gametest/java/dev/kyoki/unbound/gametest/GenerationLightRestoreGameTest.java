package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.datafixers.util.Either;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ChunkHolder;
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

/** Restoring an already-lit FULL cache must retain emission arriving through an existing neighbor halo. */
public final class GenerationLightRestoreGameTest implements FabricGameTest {
    private static final int CX = 17, CZ = 23, Y = 27;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genRestoredLightRetainsNeighborEmission(TestContext c) {
        if (skip(c, "genRestoredLightRetainsNeighborEmission", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testgenlightrestore"));
        var edge = pos(0, Y, 8); var centerSource = pos(4, Y, 10); var westSource = pos(-3, Y, 8);
        NbtCompound[] saved = new NbtCompound[1], immutableInput = new NbtCompound[1];
        @SuppressWarnings("unchecked") CompletableFuture<Chunk>[] restored = new CompletableFuture[1];
        @SuppressWarnings("unchecked") Map<BlockPos, BlockState>[] geometry = new Map[1];
        run(c, List.of(
                once(() -> {
                    calm(world.getServer());
                    GenerationGameTest.generated(world, CX, CZ);
                    GenerationGameTest.generated(world, CX - 1, CZ);
                    // Remove other emitters only inside the maximum incoming light radius. Carve
                    // the two-source corridor so this native fixture has a known exact 7→4/1 field.
                    for (BlockPos at : influence(edge).keySet())
                        if (world.getBlockState(at).getLuminance() > 0) set(world, at, Blocks.AIR.getDefaultState());
                    for (int y = Y - 3; y <= Y + 3; y++) for (int z = 4; z <= 14; z++) for (int x = -6; x <= 9; x++)
                        set(world, pos(x, y, z), Blocks.AIR.getDefaultState());
                    set(world, centerSource.up(), Blocks.STONE.getDefaultState());
                    set(world, westSource.up(), Blocks.STONE.getDefaultState());
                    set(world, centerSource, lichen());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(light(world, centerSource) == 7 && light(world, edge) == 1,
                            "center-only native fixture must produce source7 and saved edge1");
                    saved[0] = ChunkSerializer.serialize(world, world.getChunk(CX, CZ));
                    immutableInput[0] = saved[0].copy();
                    c.assertTrue(saved[0].getString("Status").equals("minecraft:full") && saved[0].getBoolean("isLightOn"),
                            "the captured cache must be actual already-lit FULL data");

                    // Use vanilla's real provider unload path, including disabled columns and
                    // retained neighbor halos. The block-world remains installed and immutable:
                    // this fixture isolates cache restoration, not holder/entity unload behavior.
                    unloadLighting(world.getChunkManager().getLightingProvider(), new ChunkPos(CX, CZ));
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    set(world, westSource, lichen());
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    c.assertTrue(light(world, westSource) == 7 && light(world, edge) == 4,
                            "real west emission must already reach the retained center halo before restoration");
                    geometry[0] = influence(edge);
                    geometry[0].replaceAll((at, ignored) -> world.getBlockState(at));
                    var decoded = ChunkSerializer.deserialize(world, world.getPointOfInterestStorage(), new ChunkPos(CX, CZ), saved[0].copy());
                    c.assertTrue(decoded instanceof WrapperProtoChunk, "FULL cache must take the native loaded WorldChunk path");
                    var loaded = ((WrapperProtoChunk) decoded).getWrappedChunk();
                    c.assertTrue(loaded.isLightOn(), "the original FULL light flag must survive native decoding");
                    var lighting = world.getChunkManager().getLightingProvider();
                    var templates = world.getServer().getStructureTemplateManager();
                    Function<Chunk, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> converter =
                            chunk -> CompletableFuture.completedFuture(Either.left(chunk));
                    restored[0] = ChunkStatus.INITIALIZE_LIGHT.runLoadTask(world, templates, lighting, converter, decoded)
                            .thenCompose(result -> ChunkStatus.LIGHT.runLoadTask(world, templates, lighting, converter, result.left().orElseThrow()))
                            .thenApply(result -> result.left().orElseThrow());
                }),
                until(() -> {
                    world.getChunkManager().getLightingProvider().tick();
                    world.getChunkManager().executeQueuedTasks();
                    return restored[0].isDone();
                }),
                once(() -> {
                    restored[0].join();
                    GenerationLightBarrier.awaitNeighborhood(world, CX, CZ);
                    for (var entry : geometry[0].entrySet())
                        c.assertTrue(world.getBlockState(entry.getKey()) == entry.getValue(), "light restoration changed block geometry at " + entry.getKey());
                    c.assertTrue(saved[0].equals(immutableInput[0]), "native restoration must not mutate saved input");
                    c.assertTrue(light(world, centerSource) == 7 && light(world, westSource) == 7,
                            "both actual emitters must remain lit after initialization");
                    c.assertTrue(light(world, edge) == 4,
                            "already-lit FULL restoration lost incoming west emission: expected4 actual=" + light(world, edge));
                })));
    }

    private static BlockState lichen() {
        return Blocks.GLOW_LICHEN.getDefaultState().with(Properties.UP, true).with(Properties.WATERLOGGED, true);
    }
    private static BlockPos pos(int x, int y, int z) { return new BlockPos(CX * 16 + x, y, CZ * 16 + z); }
    private static int light(ServerWorld world, BlockPos at) { return world.getLightLevel(LightType.BLOCK, at); }
    private static void set(ServerWorld world, BlockPos at, BlockState state) {
        world.setBlockState(at, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    /** Every possible level15 source that could affect the observed boundary cell lies in this finite domain. */
    private static Map<BlockPos, BlockState> influence(BlockPos center) {
        Map<BlockPos, BlockState> result = new LinkedHashMap<>();
        for (int y = -15; y <= 15; y++) for (int z = -15; z <= 15; z++) for (int x = -15; x <= 15; x++)
            if (Math.abs(x) + Math.abs(y) + Math.abs(z) <= 15) result.put(center.add(x, y, z), null);
        return result;
    }

    private static void unloadLighting(ServerLightingProvider provider, ChunkPos pos) {
        try {
            var method = ServerLightingProvider.class.getDeclaredMethod("updateChunkStatus", ChunkPos.class);
            method.setAccessible(true); method.invoke(provider, pos);
        } catch (IllegalAccessException | NoSuchMethodException failure) { throw new IllegalStateException(failure); }
        catch (InvocationTargetException failure) { throw new IllegalStateException(failure.getCause()); }
    }
}
