package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.worldgen.GenerationChunkSnapshot;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluid;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ChunkLevelType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.WorldTickScheduler;

/** A generation callback into an unactivated FULL neighbor must retain native pending tick delays. */
public final class GenerationPendingTickGameTest implements FabricGameTest {
    private static final int SOURCE_X = 17, Z = 19, Y = 201;
    private static final int[] POCKET_Z = {11, 4};
    // Native public radius0 tickets retain exactly FULL33, without BLOCK_TICKING activation.
    private static final ChunkTicketType<ChunkPos> RESIDENCY = ChunkTicketType.create(
            "unbound_pending_tick_fixture", java.util.Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genPendingNeighborTicksRetainDelay(TestContext c) {
        if (skip(c, "genPendingNeighborTicksRetainDelay", "single", "verify")) return;
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("testgenpendingticka"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("testgenpendingtickb"));
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] moves = new CompletableFuture[2];
        Pair[] pairs = new Pair[2], control = new Pair[1];
        long[] callbackTime = new long[2], ordinaryDeadline = new long[1];
        @SuppressWarnings("unchecked") List<OrderedTick<Fluid>>[] established = new List[1];
        NbtCompound[] saved = new NbtCompound[1], immutableInput = new NbtCompound[1];
        run(c, List.of(
                once(() -> {
                    calm(a.getServer());
                    moves[0] = engine(a).requestUnoccupied(a, new FrameState(state(a).origin(), BigInteger.valueOf(488)));
                    moves[1] = engine(b).requestUnoccupied(b, new FrameState(state(b).origin(), BigInteger.valueOf(488)));
                }),
                until(() -> moves[0].isDone() && moves[1].isDone()),
                once(() -> {
                    c.assertTrue(moves[0].join().ok() && moves[1].join().ok(), "select independent empty tick fixture worlds");
                    pairs[0] = Pair.create(c, a, Z);
                    pairs[1] = Pair.create(c, b, Z);
                    control[0] = Pair.create(c, a, Z + 3);
                    // The control recipient has already crossed vanilla activation. Generation
                    // callbacks must keep its established native absolute-deadline semantics.
                    control[0].recipient.runPostProcessing();
                    a.disableTickSchedulers(control[0].recipient);
                    c.assertTrue(!pending(fluids(control[0].recipient)), "control must be natively activated before its callback");

                    // This ordinary call is outside source post-processing while A is still fresh.
                    // It must remain an absolute deadline, even though its recipient has pending lists.
                    var ordinary = new BlockPos((SOURCE_X + 1) * 16, Y - 1, Z * 16 + 4);
                    a.scheduleBlockTick(ordinary, Blocks.STONE, 7);
                    ordinaryDeadline[0] = blocks(pairs[0].recipient).peekNextTick().triggerTick();
                    callbackTime[0] = a.getTime();
                    pairs[0].process(c);
                    control[0].process(c);
                    established[0] = queue(control[0].recipient);
                    c.assertTrue(established[0].size() == 2, "activated native control must receive both real fluid callbacks");
                }),
                until(() -> a.getTime() >= callbackTime[0] + 37),
                once(() -> {
                    pairs[0].assertResident(c); control[0].assertResident(c);
                    callbackTime[1] = b.getTime();
                    pairs[1].process(c);
                    // Persist the second real FULL recipient before activation, then use vanilla's
                    // loaded-pending scheduler. Its installed source geometry stays identical;
                    // native world scheduling is attached to the decoded scheduler at the same key.
                    saved[0] = ChunkSerializer.serialize(b, pairs[1].recipient).copy();
                    immutableInput[0] = saved[0].copy();
                    c.assertTrue(saved[0].getString("Status").equals("minecraft:full"), "pending recipient must really save FULL");
                    var decoded = ChunkSerializer.deserialize(b, b.getPointOfInterestStorage(), pairs[1].recipient.getPos(), saved[0].copy());
                    c.assertTrue(decoded instanceof WrapperProtoChunk, "saved recipient must take native FULL decoding");
                    WorldChunk loaded = ((WrapperProtoChunk)decoded).getWrappedChunk();
                    c.assertTrue(pending(fluids(loaded)), "loaded FULL recipient must retain native pending ticks");
                    assertSameGeometry(c, pairs[1].recipient, loaded);
                    pairs[1].recipient.removeChunkTickSchedulers(b);
                    pairs[1].recipient = loaded;
                    loaded.addChunkTickSchedulers(b);
                    pairs[1].assertResident(c);
                }),
                until(() -> b.getTime() >= callbackTime[1] + 13),
                once(() -> {
                    c.assertTrue(callbackTime[1] - callbackTime[0] >= 37, "the two source callbacks must occur at distinct real game times");
                    control[0].assertResident(c);
                    for (Pair pair : pairs) {
                        pair.assertResident(c);
                        pair.recipient.runPostProcessing();
                        pair.world.disableTickSchedulers(pair.recipient);
                    }
                    c.assertTrue(queue(control[0].recipient).equals(established[0]),
                            "generation residence/activation changed an already-activated recipient's deadlines or order");
                    var ordinary = blocks(pairs[0].recipient).peekNextTick();
                    c.assertTrue(ordinary != null && ordinary.triggerTick() == ordinaryDeadline[0] && ordinary.triggerTick() < a.getTime(),
                            "an ordinary established deadline must retain its actual negative age");
                    c.assertTrue(saved[0].equals(immutableInput[0]), "native pending activation changed saved input");
                    NbtList first = ChunkSerializer.serialize(a, pairs[0].recipient).getList("fluid_ticks", NbtElement.COMPOUND_TYPE);
                    NbtList second = ChunkSerializer.serialize(b, pairs[1].recipient).getList("fluid_ticks", NbtElement.COMPOUND_TYPE);
                    c.assertTrue(first.equals(second), "native unactivated neighbor tick delay/order aged with residence: live=" + first + " saved=" + second);
                    for (NbtElement element : first) c.assertTrue(((NbtCompound)element).getInt("t") == 5,
                            "the actual native future execution delay must remain the generated water rate5");
                    List<OrderedTick<Fluid>> qa = queue(pairs[0].recipient), qb = queue(pairs[1].recipient);
                    c.assertTrue(qa.size() == 2 && qb.size() == 2, "both native execution queues must retain both water updates");
                    for (int i = 0; i < qa.size(); i++)
                        c.assertTrue(qa.get(i).pos().equals(qb.get(i).pos()) && qa.get(i).priority() == qb.get(i).priority()
                                        && qa.get(i).triggerTick() - a.getTime() == qb.get(i).triggerTick() - b.getTime(),
                                "future native poll order/deadlines differ after activation");
                    for (Pair pair : pairs) pair.release();
                    control[0].release();
                })));
    }

    private static final class Pair {
        private final ServerWorld world;
        private final WorldChunk source;
        private final WorldChunk installedRecipient;
        private WorldChunk recipient;
        private final WorldChunk processing;

        private Pair(ServerWorld world, WorldChunk source, WorldChunk recipient, WorldChunk processing) {
            this.world = world; this.source = source; this.recipient = recipient; this.installedRecipient = recipient; this.processing = processing;
        }

        static Pair create(TestContext c, ServerWorld world, int cz) {
            for (int x = SOURCE_X; x <= SOURCE_X + 1; x++) {
                var pos = new ChunkPos(x, cz);
                world.getChunkManager().addTicket(RESIDENCY, pos, 0, pos);
            }
            // Request FULL only, not GenerationGameTest.generated: that helper intentionally
            // executes activation and would hide the unactivated recipient state under test.
            WorldChunk source = world.getChunk(SOURCE_X, cz), recipient = world.getChunk(SOURCE_X + 1, cz);
            for (var chunk : List.of(source, recipient)) for (var section : chunk.getSectionArray())
                c.assertTrue(section.isEmpty(), "generation tick fixture requires untouched empty source geometry");
            for (int z : POCKET_Z) {
                for (int x = 14; x <= 17; x++) for (int dz = -1; dz <= 1; dz++) {
                    put(world, new BlockPos(SOURCE_X * 16 + x, Y - 1, cz * 16 + z + dz), Blocks.STONE.getDefaultState());
                    if (dz != 0 || x == 14 || x == 17)
                        put(world, new BlockPos(SOURCE_X * 16 + x, Y, cz * 16 + z + dz), Blocks.STONE.getDefaultState());
                }
                put(world, new BlockPos(SOURCE_X * 16 + 15, Y, cz * 16 + z), Blocks.WATER.getDefaultState());
            }
            var lighting = world.getChunkManager().getLightingProvider();
            for (var chunk : List.of(source, recipient)) {
                Heightmap.populateHeightmaps(chunk, ChunkStatus.FULL.getHeightmapTypes());
                chunk.refreshSurfaceY();
                for (int i = 0; i < chunk.getSectionArray().length; i++) if (!chunk.getSectionArray()[i].isEmpty())
                    lighting.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(i)), false);
                lighting.propagateLight(chunk.getPos());
                c.assertTrue(chunk.getFluidTickScheduler().getTickCount() == 0 && chunk.getBlockTickScheduler().getTickCount() == 0,
                        "direct geometry setup must leave all target queues genuinely empty");
            }
            GenerationLightBarrier.awaitNeighborhood(world, SOURCE_X, cz);
            var proto = new ProtoChunk(source.getPos(), UpgradeData.NO_UPGRADE_DATA, world,
                    world.getRegistryManager().get(RegistryKeys.BIOME), null);
            var sections = GenerationChunkSnapshot.copySections(source.getSectionArray());
            System.arraycopy(sections, 0, proto.getSectionArray(), 0, sections.length);
            for (var entry : source.getHeightmaps()) proto.setHeightmap(entry.getKey(), entry.getValue().asLongArray().clone());
            proto.setLightOn(source.isLightOn());
            for (int z : POCKET_Z) proto.markBlockForPostProcessing(new BlockPos(SOURCE_X * 16 + 15, Y, cz * 16 + z));
            WorldChunk processing = new WorldChunk(world, proto, null);
            c.assertTrue(pending(fluids(recipient)), "real fresh FULL recipient must still have native pending lists");
            Pair pair = new Pair(world, source, recipient, processing);
            pair.assertResident(c);
            return pair;
        }

        void process(TestContext c) {
            assertResident(c);
            String before = diagnostic();
            c.assertTrue(fluids(recipient).getTickCount() == 0, "recipient queue must be empty immediately before first native enqueue: " + before);
            processing.runPostProcessing();
            NbtList ticks = (NbtList)fluids(recipient).toNbt(world.getTime(), fluid -> net.minecraft.registry.Registries.FLUID.getId(fluid).toString());
            c.assertTrue(ticks.size() == 2, "two real source fluid callbacks must enqueue two actual receiving ticks: " + ticks
                    + "; before=" + before + "; after=" + diagnostic());
            for (NbtElement element : ticks) {
                NbtCompound tick = (NbtCompound)element;
                c.assertTrue(tick.getString("i").equals("minecraft:flowing_water") && tick.getInt("t") == 5
                                && tick.getInt("x") == (SOURCE_X + 1) * 16 && tick.getInt("y") == Y,
                        "first native enqueue must have actual crossing-water position/rate: " + tick);
            }
            for (int z : POCKET_Z)
                c.assertTrue(!world.getFluidState(new BlockPos((SOURCE_X + 1) * 16, Y, source.getPos().z * 16 + z)).isEmpty(),
                        "native source post-processing must actually flow across the recipient boundary");
            assertResident(c);
        }

        private void assertResident(TestContext c) {
            c.assertTrue(world.getChunk(source.getPos().x, source.getPos().z) == source
                            && world.getChunk(installedRecipient.getPos().x, installedRecipient.getPos().z) == installedRecipient,
                    "FULL33 fixture residency must preserve the installed native chunks: " + diagnostic());
            c.assertTrue(source.getLevelType() == ChunkLevelType.FULL && installedRecipient.getLevelType() == ChunkLevelType.FULL,
                    "fixture tickets must retain real FULL33 without BLOCK_TICKING: " + source.getLevelType() + "/" + installedRecipient.getLevelType());
            c.assertTrue(registered() == fluids(recipient), "native world scheduler must match the intended recipient: " + diagnostic());
        }

        private void release() {
            world.getChunkManager().removeTicket(RESIDENCY, source.getPos(), 0, source.getPos());
            world.getChunkManager().removeTicket(RESIDENCY, installedRecipient.getPos(), 0, installedRecipient.getPos());
        }

        private ChunkTickScheduler<?> registered() {
            try {
                var field = WorldTickScheduler.class.getDeclaredField("chunkTickSchedulers");
                field.setAccessible(true);
                var schedulers = (it.unimi.dsi.fastutil.longs.Long2ObjectMap<?>)field.get(world.getFluidTickScheduler());
                return (ChunkTickScheduler<?>)schedulers.get(recipient.getPos().toLong());
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }

        private String diagnostic() {
            try {
                var registered = registered();
                var own = fluids(recipient);
                return world.getRegistryKey().getValue() + "/" + recipient.getPos() + " time=" + world.getTime()
                        + " own=" + scheduler(own) + " registered=" + scheduler(registered)
                        + " same=" + (own == registered);
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }

        private String scheduler(ChunkTickScheduler<?> value) throws ReflectiveOperationException {
            if (value == null) return "null";
            var field = ChunkTickScheduler.class.getDeclaredField("ticks");
            field.setAccessible(true);
            Object pending = field.get(value);
            var membershipField = ChunkTickScheduler.class.getDeclaredField("queuedTicks");
            membershipField.setAccessible(true);
            var membership = (java.util.Set<?>)membershipField.get(value);
            var first = new BlockPos((SOURCE_X + 1) * 16, Y, source.getPos().z * 16 + POCKET_Z[0]);
            var second = new BlockPos((SOURCE_X + 1) * 16, Y, source.getPos().z * 16 + POCKET_Z[1]);
            return Integer.toHexString(System.identityHashCode(value)) + "[pending="
                    + (pending == null ? "null" : ((List<?>)pending).size()) + ",queue=" + value.getQueueAsStream().count()
                    + ",count=" + value.getTickCount() + ",members=" + membership.size()
                    + ",positions=" + membership.contains(OrderedTick.create(net.minecraft.fluid.Fluids.FLOWING_WATER, first))
                    + "/" + membership.contains(OrderedTick.create(net.minecraft.fluid.Fluids.FLOWING_WATER, second)) + "]";
        }
    }

    private static void put(ServerWorld world, BlockPos pos, BlockState state) {
        var chunk = world.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        chunk.getSectionArray()[chunk.getSectionIndex(pos.getY())].setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state);
        chunk.setNeedsSaving(true);
    }

    @SuppressWarnings("unchecked") private static ChunkTickScheduler<Fluid> fluids(WorldChunk chunk) {
        return (ChunkTickScheduler<Fluid>)chunk.getFluidTickScheduler();
    }
    @SuppressWarnings("unchecked") private static ChunkTickScheduler<Block> blocks(WorldChunk chunk) {
        return (ChunkTickScheduler<Block>)chunk.getBlockTickScheduler();
    }
    private static boolean pending(ChunkTickScheduler<?> scheduler) {
        try { var field = ChunkTickScheduler.class.getDeclaredField("ticks"); field.setAccessible(true); return field.get(scheduler) != null; }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }
    private static List<OrderedTick<Fluid>> queue(WorldChunk chunk) {
        return fluids(chunk).getQueueAsStream().sorted(OrderedTick.TRIGGER_TICK_COMPARATOR).toList();
    }
    private static void assertSameGeometry(TestContext c, WorldChunk a, WorldChunk b) {
        var pos = new BlockPos.Mutable();
        for (int y = a.getBottomY(); y < a.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            pos.set(a.getPos().getStartX() + x, y, a.getPos().getStartZ() + z);
            c.assertTrue(a.getBlockState(pos) == b.getBlockState(pos), "saved recipient changed geometry at " + pos);
        }
    }
}
