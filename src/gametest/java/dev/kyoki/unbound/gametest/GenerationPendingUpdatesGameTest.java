package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.worldgen.GenerationChunkSnapshot;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluid;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.TickPriority;
import net.minecraft.world.tick.WorldTickScheduler;

/** Saving a FULL chunk before its first post-processing must not change the eventual fluid execution order. */
public final class GenerationPendingUpdatesGameTest implements FabricGameTest {
    private static final int CX = 17, CZ = 19, Y = 201;
    private static final int[][] SOURCES = {{11, 4}, {4, 11}, {4, 4}};

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genSavedPendingPostProcessing(TestContext c) {
        if (skip(c, "genSavedPendingPostProcessing", "single", "verify")) return;
        run(c, List.of(once(() -> {
            var world = GenerationGameTest.world(c, GenerationGameTest.key("testgenpostpending"));
            calm(world.getServer());
            GenerationGameTest.generated(world, CX, CZ);
            WorldChunk live = world.getChunk(CX, CZ);
            resetWaterPockets(world, live);
            var proto = new ProtoChunk(live.getPos(), UpgradeData.NO_UPGRADE_DATA, world,
                    world.getRegistryManager().get(RegistryKeys.BIOME), null);
            var sections = GenerationChunkSnapshot.copySections(live.getSectionArray());
            System.arraycopy(sections, 0, proto.getSectionArray(), 0, sections.length);
            for (var entry : live.getHeightmaps()) proto.setHeightmap(entry.getKey(), entry.getValue().asLongArray().clone());
            proto.setLightOn(live.isLightOn());
            for (int[] source : SOURCES) proto.markBlockForPostProcessing(pos(source[0], Y, source[1]));
            // This constructor is the real fresh ProtoChunk→WorldChunk path. The real LEVELCHUNK
            // decoder below deliberately uses the other native constructor, without the fresh flag.
            WorldChunk fresh = new WorldChunk(world, proto, null);
            long time = world.getTime();
            @SuppressWarnings("unchecked") var originalBlocks = (ChunkTickScheduler<Block>) fresh.getBlockTickScheduler();
            var firstSaved = pos(11, Y + 2, 11); var secondSaved = pos(2, Y + 2, 2);
            originalBlocks.scheduleTick(new OrderedTick<>(Blocks.STONE, firstSaved, time + 7, TickPriority.NORMAL, 9));
            originalBlocks.scheduleTick(new OrderedTick<>(Blocks.DIRT, secondSaved, time + 7, TickPriority.NORMAL, 10));
            NbtCompound saved = ChunkSerializer.serialize(world, fresh);
            c.assertTrue(saved.getString("Status").equals("minecraft:full"), "fixture must serialize the actual FULL/LEVELCHUNK path");
            c.assertTrue(pending(saved) == SOURCES.length, "save must retain every unexecuted generation update");
            var savedInput = saved.copy();
            ProtoChunk decoded = ChunkSerializer.deserialize(world, world.getPointOfInterestStorage(), new ChunkPos(CX, CZ), saved.copy());
            c.assertTrue(decoded instanceof WrapperProtoChunk, "native FULL deserialize must produce the loaded WorldChunk wrapper");
            WorldChunk loaded = ((WrapperProtoChunk) decoded).getWrappedChunk();
            c.assertTrue(countPending(loaded) == SOURCES.length, "loaded chunk lost its pending generation work");

            // Native fluid callbacks use their real ServerWorld and enqueue in its installed chunk
            // scheduler. Both independent processing objects hold identical cloned source blocks;
            // reset that real world between executions rather than publishing manufactured chunks.
            List<String> first = processAndPoll(world, live, fresh);
            c.assertTrue(first.size() > 1, "native pending fluid callbacks must schedule multiple real future ticks");
            resetWaterPockets(world, live);
            assertSameSource(c, fresh, loaded, live);
            List<String> second = processAndPoll(world, live, loaded);
            c.assertTrue(first.equals(second), "saved-before-activation fluid execution order differs: fresh=" + first + " loaded=" + second);
            c.assertTrue(countPending(fresh) == 0 && countPending(loaded) == 0, "both native update queues must actually execute");
            loaded.disableTickSchedulers(time);
            @SuppressWarnings("unchecked") var restoredBlocks = (ChunkTickScheduler<Block>) loaded.getBlockTickScheduler();
            var one = restoredBlocks.pollNextTick(); var two = restoredBlocks.pollNextTick();
            c.assertTrue(one != null && one.type() == Blocks.STONE && one.pos().equals(firstSaved)
                    && two != null && two.type() == Blocks.DIRT && two.pos().equals(secondSaved),
                    "loaded established tick ties must keep their saved execution order");
            c.assertTrue(restoredBlocks.pollNextTick() == null && saved.equals(savedInput), "activation changed saved input or tick membership");
        })));
    }

    private static BlockPos pos(int x, int y, int z) { return new BlockPos(CX * 16 + x, y, CZ * 16 + z); }

    private static void resetWaterPockets(ServerWorld world, WorldChunk chunk) {
        for (int y = Y - 1; y <= Y + 2; y++) for (int z = 1; z <= 14; z++) for (int x = 1; x <= 14; x++) {
            boolean wall = y == Y - 1 || x == 1 || x == 14 || z == 1 || z == 14;
            world.setBlockState(pos(x, y, z), (wall ? Blocks.STONE : Blocks.AIR).getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
        for (int[] source : SOURCES) world.setBlockState(pos(source[0], Y, source[1]), Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        chunk.disableTickSchedulers(world.getTime());
        @SuppressWarnings("unchecked") var fluids = (ChunkTickScheduler<Fluid>) chunk.getFluidTickScheduler();
        @SuppressWarnings("unchecked") var blocks = (ChunkTickScheduler<Block>) chunk.getBlockTickScheduler();
        @SuppressWarnings("unchecked") var worldFluids = (WorldTickScheduler<Fluid>) world.getFluidTickScheduler();
        @SuppressWarnings("unchecked") var worldBlocks = (WorldTickScheduler<Block>) world.getBlockTickScheduler();
        // WorldTickScheduler:69-74 removes the old next-trigger entry and consumer; reinstalling the
        // now-empty native queue prevents the second run inheriting stale world tick-head metadata.
        worldFluids.removeChunkTickScheduler(chunk.getPos()); worldBlocks.removeChunkTickScheduler(chunk.getPos());
        fluids.removeTicksIf(tick -> true); blocks.removeTicksIf(tick -> true);
        worldFluids.addChunkTickScheduler(chunk.getPos(), fluids); worldBlocks.addChunkTickScheduler(chunk.getPos(), blocks);
    }

    private static List<String> processAndPoll(ServerWorld world, WorldChunk live, WorldChunk processing) {
        processing.runPostProcessing();
        live.disableTickSchedulers(world.getTime());
        @SuppressWarnings("unchecked") var scheduler = (ChunkTickScheduler<Fluid>) live.getFluidTickScheduler();
        List<String> result = new ArrayList<>();
        for (OrderedTick<Fluid> tick; (tick = scheduler.pollNextTick()) != null;)
            result.add(Registries.FLUID.getId(tick.type()) + " " + tick.pos() + " " + (tick.triggerTick() - world.getTime()) + " " + tick.priority());
        return List.copyOf(result);
    }

    private static void assertSameSource(TestContext c, WorldChunk fresh, WorldChunk loaded, WorldChunk live) {
        for (int y = Y - 1; y <= Y + 2; y++) for (int z = 1; z <= 14; z++) for (int x = 1; x <= 14; x++) {
            var at = pos(x, y, z);
            c.assertTrue(fresh.getBlockState(at) == live.getBlockState(at) && loaded.getBlockState(at) == live.getBlockState(at),
                    "fresh, loaded and receiving live block states must match before processing at " + at);
        }
    }

    private static int countPending(WorldChunk chunk) {
        int count = 0;
        for (var section : chunk.getPostProcessingLists()) if (section != null) count += section.size();
        return count;
    }

    private static int pending(NbtCompound nbt) {
        int count = 0;
        for (NbtElement section : nbt.getList("PostProcessing", NbtElement.LIST_TYPE)) count += ((net.minecraft.nbt.NbtList) section).size();
        return count;
    }
}
