package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.simulation.CanonicalPageSimulation;
import dev.kyoki.unbound.simulation.SimulationCatchUp;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.NetherWartBlock;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.TickPriority;

/** Saved per-section clocks, actual canonical admission, then native tickable activation. */
public final class CanonicalPageSimulationGameTest implements FabricGameTest {
    private static final RegistryKey<World> WORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections"));
    private static final ChunkPos POS = new ChunkPos(26, 26);
    private static final int[] HEIGHTS = {256, 288, 320};

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalPageSimulationCatchUp(TestContext c) {
        if (skip(c, "canonicalPageSimulationCatchUp", "single", "verify")) return;
        ServerWorld world = c.getWorld().getServer().getWorld(WORLD);
        c.assertTrue(world != null, "canonical1536 fixture exists");
        FrameState[] sourceFrame = new FrameState[1];
        WorldChunk[] source = new WorldChunk[1], restored = new WorldChunk[1];
        CompletableFuture<?>[] load = new CompletableFuture[1];
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        NbtCompound[] initial = new NbtCompound[3];
        long[] clocks = new long[2];
        @SuppressWarnings("unchecked") OrderedTick<Block>[] assigned = new OrderedTick[2];
        List<Step> steps = List.of(
                once(() -> {
                    calm(world.getServer()); sourceFrame[0] = state(world);
                    c.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536, "actual native1536 page window");
                    load[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(POS.x, POS.z, ChunkStatus.FULL, true);
                }),
                until(() -> load[0].isDone() && world.getTime() >= 500),
                once(() -> {
                    load[0].join(); source[0] = world.getChunk(POS.x, POS.z);
                    for (int i = 0; i < HEIGHTS.length; i++) {
                        BlockPos furnace = furnace(HEIGHTS[i]);
                        world.setBlockState(furnace.down(), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
                        world.setBlockState(furnace, Blocks.FURNACE.getDefaultState(), Block.NOTIFY_LISTENERS);
                        var entity = (AbstractFurnaceBlockEntity)world.getBlockEntity(furnace);
                        c.assertTrue(entity != null, "native furnace in section" + Math.floorDiv(HEIGHTS[i], 16));
                        entity.setStack(0, new ItemStack(Items.RAW_IRON, 64));
                        entity.setStack(1, new ItemStack(Items.COAL, 64));
                        initial[i] = entity.createNbt().copy();
                        for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) {
                            BlockPos crop = new BlockPos(POS.getStartX() + x, HEIGHTS[i], POS.getStartZ() + z);
                            world.setBlockState(crop.down(), Blocks.SOUL_SAND.getDefaultState(), Block.NOTIFY_LISTENERS);
                            world.setBlockState(crop, Blocks.NETHER_WART.getDefaultState(), Block.NOTIFY_LISTENERS);
                        }
                    }
                    // Controlled saved epochs isolate page ownership from unrelated world-generation time.
                    // No work is advanced here: both real native furnaces/crops remain at their initial states.
                    clocks[0] = world.getTime() - 400; clocks[1] = world.getTime() - 40;
                    var clockNbt = new NbtCompound();
                    CanonicalPageSimulation.prepare(clockNbt, Map.of(HEIGHTS[0] / 16, clock(clocks[0], 4096),
                            HEIGHTS[1] / 16, clock(clocks[1], 0)), false);
                    CanonicalPageSimulation.restored(source[0], clockNbt);
                    for (int i = 0; i < assigned.length; i++) {
                        BlockPos lamp = furnace(HEIGHTS[i]).east(2);
                        world.setBlockState(lamp, Blocks.REDSTONE_LAMP.getDefaultState(), Block.NOTIFY_LISTENERS);
                        assigned[i] = new OrderedTick<>(Blocks.REDSTONE_LAMP, lamp, world.getTime() + 1000000, TickPriority.HIGH, 7 + 10 * i);
                        source[0].getBlockTickScheduler().scheduleTick(assigned[i]);
                    }
                    source[0].setNeedsSaving(true);
                    move[0] = engine(world).requestUnoccupied(world, sourceFrame[0].movedPages(1));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "real canonical save/drain/unload and256-block page shift");
                    load[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(POS.x, POS.z, ChunkStatus.FULL, true);
                }),
                until(() -> load[0].isDone()),
                once(() -> {
                    load[0].join(); restored[0] = world.getChunk(POS.x, POS.z);
                    c.assertTrue(restored[0] != source[0] && restored[0].isLightOn(), "new actual native FULL object passes lighting admission");
                    c.assertTrue(CanonicalPageSimulation.pending(restored[0]), "FULL admission defers page simulation until native activation");
                    NbtCompound saved = ChunkSerializer.serialize(world, restored[0]);
                    for (int i = 0; i < HEIGHTS.length; i++) {
                        c.assertTrue(initial[i].equals(((AbstractFurnaceBlockEntity)world.getBlockEntity(furnace(HEIGHTS[i] - 256))).createNbt()), "FULL33 furnace cannot tick or catch up before activation");
                        NbtCompound metadata = CanonicalPageSimulation.sectionMetadata(saved, (HEIGHTS[i] - 256) / 16);
                        if (i < clocks.length) c.assertTrue(metadata.getLong(SimulationCatchUp.TIME_TAG) == clocks[i], "each saved clock follows its logical section");
                        else c.assertFalse(metadata.contains(SimulationCatchUp.TIME_TAG), "fresh section does not inherit either old page clock");
                    }
                    world.setChunkForced(POS.x, POS.z, true);
                }),
                () -> {
                    if (!CanonicalPageSimulation.pending(restored[0])) return true;
                    for (int i = 0; i < HEIGHTS.length; i++)
                        c.assertTrue(initial[i].equals(((AbstractFurnaceBlockEntity)world.getBlockEntity(furnace(HEIGHTS[i] - 256))).createNbt()), "BE ticking stays blocked while native neighbourhood activation waits");
                    return false;
                },
                once(() -> {
                    long activated = world.getTime();
                    for (int i = 0; i < HEIGHTS.length; i++) {
                        BlockPos at = furnace(HEIGHTS[i] - 256);
                        var entity = (AbstractFurnaceBlockEntity)world.getBlockEntity(at);
                        long elapsed = i < clocks.length ? activated - clocks[i] : 0;
                        assertNativeFurnace(c, entity, world.getBlockState(at).get(AbstractFurnaceBlock.LIT), initial[i], elapsed, i);
                        for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) {
                            var crop = world.getBlockState(new BlockPos(POS.getStartX() + x, HEIGHTS[i] - 256, POS.getStartZ() + z));
                            c.assertTrue(crop.isOf(Blocks.NETHER_WART) && crop.get(NetherWartBlock.AGE) == (i == 0 ? 3 : 0),
                                    "section-specific native crop age uses its own saved clock/rate, or no elapsed age for fresh section" + i);
                        }
                    }
                    c.assertFalse(((AbstractFurnaceBlockEntity)world.getBlockEntity(furnace(HEIGHTS[0] - 256))).createNbt()
                            .equals(((AbstractFurnaceBlockEntity)world.getBlockEntity(furnace(HEIGHTS[1] - 256))).createNbt()), "different saved clocks produce different native furnace work");
                    for (var original : assigned) {
                        var expected = new OrderedTick<>(original.type(), original.pos().down(256), original.triggerTick(), original.priority(), original.subTickOrder());
                        c.assertTrue(((ChunkTickScheduler<Block>)restored[0].getTickSchedulers().blocks()).getQueueAsStream().anyMatch(expected::equals), "assigned deadline, priority and tie order remain exact through native activation");
                    }
                    NbtCompound once = ((AbstractFurnaceBlockEntity)world.getBlockEntity(furnace(HEIGHTS[0] - 256))).createNbt();
                    world.disableTickSchedulers(restored[0]);
                    c.assertTrue(once.equals(((AbstractFurnaceBlockEntity)world.getBlockEntity(furnace(HEIGHTS[0] - 256))).createNbt()), "repeated native activation never repeats frozen work");
                    world.setChunkForced(POS.x, POS.z, false);
                }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { world.setChunkForced(POS.x, POS.z, false); throw failure; }
        }).toList());
    }

    private static BlockPos furnace(int y) { return new BlockPos(POS.getStartX() + 8, y, POS.getStartZ() + 8); }

    private static NbtCompound clock(long time, int speed) {
        var metadata = new NbtCompound(); metadata.putLong(SimulationCatchUp.TIME_TAG, time); metadata.putInt(SimulationCatchUp.SPEED_TAG, speed); return metadata;
    }

    private static void assertNativeFurnace(TestContext c, AbstractFurnaceBlockEntity actual, boolean lit,
            NbtCompound initial, long elapsed, int section) {
        BlockPos at = c.getAbsolutePos(new BlockPos(5, 3, 5));
        NbtCompound observed = actual.createNbt();
        boolean matches = false;
        // The script observes the native tickable future after at most two ordinary world ticks.
        for (long ticks = Math.max(0, elapsed - 2); ticks <= elapsed + 2; ticks++) {
            // Native furnace readNbt preserves existing RecipesUsed map entries. A new BE
            // makes every independent continuous oracle start with exactly the saved state.
            c.getWorld().setBlockState(at, Blocks.AIR.getDefaultState());
            c.getWorld().setBlockState(at, Blocks.FURNACE.getDefaultState());
            var control = (AbstractFurnaceBlockEntity)c.getWorld().getBlockEntity(at);
            control.readNbt(initial.copy());
            for (long tick = 0; tick < ticks; tick++) AbstractFurnaceBlockEntity.tick(c.getWorld(), at, c.getWorld().getBlockState(at), control);
            if (observed.equals(control.createNbt()) && lit == c.getWorld().getBlockState(at).get(AbstractFurnaceBlock.LIT)) { matches = true; break; }
        }
        c.getWorld().setBlockState(at, Blocks.AIR.getDefaultState());
        c.assertTrue(matches, "section" + section + " complete furnace state agrees with independent continuous native ticks at elapsed" + elapsed + " within2 activation ticks: " + observed);
    }
}
