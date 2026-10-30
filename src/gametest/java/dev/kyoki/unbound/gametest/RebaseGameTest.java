package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** Phase 3 (frame and rebase engine). Every test runs against the real server, the real engine and the real pager. */
public class RebaseGameTest implements FabricGameTest {

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void rebaseSmoke(TestContext context) {
        if (skip(context, "rebaseSmoke", "single", "verify")) return;
        ServerWorld w = flat(context);
        // Everything is evaluated when the test actually runs (it may have waited for the lock while other tests moved the frame).
        FrameState[] start = new FrameState[1];
        BlockPos[] at = new BlockPos[1], moved = new BlockPos[1];
        CompletableFuture<RebaseEngine.Result>[] result = new CompletableFuture[1];
        run(context, List.of(
                once(() -> {
                    start[0] = state(w);
                    at[0] = new BlockPos(5, RebaseFixture.STAND_Y, 5);
                    moved[0] = at[0].add(-131_072, 0, 0);
                    w.getChunk(at[0].getX() >> 4, at[0].getZ() >> 4);
                    w.setBlockState(at[0], Blocks.DIAMOND_BLOCK.getDefaultState());
                    result[0] = engine(w).request(w, 1, 0, 0);
                }),
                until(() -> result[0].isDone()),
                once(() -> {
                    context.assertTrue(result[0].join().ok(), "rebase failed: " + result[0].join().message());
                    context.assertTrue(state(w).origin().sectorX().equals(start[0].origin().sectorX().add(java.math.BigInteger.ONE)), "frame advanced one sector");
                    w.getChunk(moved[0].getX() >> 4, moved[0].getZ() >> 4);
                    context.assertTrue(w.getBlockState(moved[0]).isOf(Blocks.DIAMOND_BLOCK), "the diamond block is at the same logical spot");
                })));
    }

    // ------------------------------------------------------------------ shared steps

    /** Force-load the fixture square under the CURRENT frame, photograph it into {@code slot[0]}, release it and let the world empty out. */
    static Step photograph(ServerWorld w, Snapshot[] slot) { return photograph(w, slot, RebaseFixture.size); }

    /** Same, for the {@code edge} x {@code edge} chunk corner of the fixture square (smaller squares keep the long chaos run affordable). */
    static Step photograph(ServerWorld w, Snapshot[] slot, int edge) {
        return lazy(() -> {
            int[] base = RebaseFixture.baseChunk(state(w));
            List<Step> steps = new ArrayList<>(RebaseFixture.load(w, base, edge));
            steps.add(once(() -> {
                slot[0] = Snapshot.take(w, base[0], base[1], edge);
            }));
            if (edge >= 8) {
                // A chunk's scheduled ticks join the world's scheduler a moment after the chunk reports FULL: poll, don't glance.
                int[] waited = {0};
                steps.add(until(() -> {
                    slot[0].tickProblems = RebaseFixture.checkTicks(w, state(w));
                    return slot[0].tickProblems.isEmpty() || ++waited[0] > 200;
                }));
            }
            steps.add(RebaseFixture.unload(w, base, edge));
            return steps;
        });
    }

    static String joined(List<String> diffs) {
        return diffs.size() + " difference(s):\n  " + String.join("\n  ", diffs.subList(0, Math.min(10, diffs.size())));
    }

    static Step rebase(ServerWorld w, int sx, int sz, int sy, CompletableFuture<RebaseEngine.Result>[] slot, int i) {
        return lazy(() -> List.of(
                once(() -> slot[i] = engine(w).request(w, sx, sz, sy)),
                until(() -> slot[i].isDone()),
                once(() -> { if (!slot[i].join().ok()) throw new IllegalStateException("rebase failed: " + slot[i].join().message()); })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void rebaseRoundTripChecksum(TestContext context) {
        if (skip(context, "rebaseRoundTripChecksum", "single", "verify")) return;
        ServerWorld w = flat(context);
        Snapshot[] s0 = new Snapshot[1], s1 = new Snapshot[1], s2 = new Snapshot[1];
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        double[][] pos0 = new double[1][];
        String[] inv0 = new String[1];
        FrameState[] f0 = new FrameState[1];
        CompletableFuture<RebaseEngine.Result>[] r = new CompletableFuture[2];
        long[] forced0 = new long[1];
        int dx = FrameConstants.SECTOR_BLOCKS;

        List<Step> steps = new ArrayList<>(RebaseFixture.ensure(w, 32, null));
        steps.add(once(() -> {
            f0[0] = state(w);
            int[] base = RebaseFixture.baseChunk(f0[0]);
            player[0] = player(w.getServer(), w, "rt-player", (base[0] + 16) * 16 + 8.5, RebaseFixture.STAND_Y, (base[1] + 16) * 16 + 8.5);
            player[0].getInventory().setStack(0, new ItemStack(Items.DIAMOND, 5));
            player[0].getInventory().setStack(5, new ItemStack(Items.IRON_PICKAXE, 1));
            pos0[0] = new double[]{player[0].getX(), player[0].getY(), player[0].getZ()};
            inv0[0] = player[0].getInventory().writeNbt(new NbtList()).toString();
            forced0[0] = ChunkPos.toLong(base[0] + RebaseFixture.size + 8, base[1]);
            w.setChunkForced(ChunkPos.getPackedX(forced0[0]), ChunkPos.getPackedZ(forced0[0]), true);
        }));
        steps.add(photograph(w, s0));
        steps.add(rebase(w, 1, 0, 0, r, 0));
        steps.add(once(() -> {
            context.assertTrue(state(w).origin().sectorX().equals(f0[0].origin().sectorX().add(java.math.BigInteger.ONE)), "the frame moved one sector in +X");
            context.assertTrue(player[0].getWorld() == w, "the player is back in the UNBOUND dimension");
            context.assertTrue(player[0].getX() == pos0[0][0] - dx && player[0].getY() == pos0[0][1] && player[0].getZ() == pos0[0][2],
                    "the player stands at the same logical spot: expected " + (pos0[0][0] - dx) + " got " + player[0].getX());
            context.assertTrue(player[0].getInventory().writeNbt(new NbtList()).toString().equals(inv0[0]), "inventory is untouched");
            long moved = ChunkPos.toLong(ChunkPos.getPackedX(forced0[0]) - dx / 16, ChunkPos.getPackedZ(forced0[0]));
            context.assertTrue(w.getForcedChunks().contains(moved), "the forced chunk followed the frame");
            context.assertTrue(!w.getForcedChunks().contains(forced0[0]), "the forced chunk is no longer at its old physical spot");
        }));
        steps.add(photograph(w, s1));
        steps.add(once(() -> {
            List<String> d = s0[0].diff(s1[0]);
            context.assertTrue(d.isEmpty(), "after +1 sector the square must be identical to the original: " + joined(d));
            List<String> shifted = s0[0].shiftDiff(s1[0], -dx, 0, 0);
            context.assertTrue(shifted.isEmpty(), "viewed mid-way the square must be the original shifted by exactly -" + dx + ": " + joined(shifted));
            List<String> ticks = s1[0].tickProblems;
            context.assertTrue(ticks.isEmpty(), "scheduled ticks survived: " + ticks);
        }));
        steps.add(rebase(w, -1, 0, 0, r, 1));
        steps.add(photograph(w, s2));
        steps.add(once(() -> {
            context.assertTrue(state(w).equals(f0[0]), "back on the original frame");
            List<String> d = s0[0].diff(s2[0]);
            context.assertTrue(d.isEmpty(), "after +1 then -1 the square must equal the original: " + joined(d));
            List<String> shifted = s0[0].shiftDiff(s2[0], 0, 0, 0);
            context.assertTrue(shifted.isEmpty(), "and sit at the original physical coordinates: " + joined(shifted));
            context.assertTrue(player[0].getX() == pos0[0][0] && player[0].getY() == pos0[0][1] && player[0].getZ() == pos0[0][2], "the player is back at the exact original position");
            context.assertTrue(player[0].getInventory().writeNbt(new NbtList()).toString().equals(inv0[0]), "inventory is untouched after the round trip");
            context.assertTrue(w.getForcedChunks().contains(forced0[0]), "the forced chunk is back");
            w.setChunkForced(ChunkPos.getPackedX(forced0[0]), ChunkPos.getPackedZ(forced0[0]), false);
            disconnect(w.getServer(), player[0]);
        }));
        run(context, steps);
    }

    // ------------------------------------------------------------------ P3.3 chaos

    /** Deterministic pseudo-random walk of whole-sector moves that crosses zero on both axes, uses diagonals, and stays near the fixture. */
    static int[][] chaosMoves(int count, int startX, int startZ) {
        java.util.Random rnd = new java.util.Random(20260101L);
        int[][] scripted = {{-2, -1}, {5, 2}, {-6, 0}, {0, -5}, {3, 3}, {-4, 4}, {1, 0}, {0, 1}, {-1, -1}, {7, -7}};
        int[][] moves = new int[count][];
        int x = startX, z = startZ;
        for (int i = 0; i < count; i++) {
            int dx, dz;
            if (i < scripted.length) { dx = scripted[i][0]; dz = scripted[i][1]; }
            else {
                do { dx = rnd.nextInt(7) - 3; dz = rnd.nextInt(7) - 3; } while (dx == 0 && dz == 0);
                if (Math.abs(x + dx) > 30) dx = -Integer.signum(x) * Math.abs(dx == 0 ? 1 : dx);
                if (Math.abs(z + dz) > 30) dz = -Integer.signum(z) * Math.abs(dz == 0 ? 1 : dz);
                if (dx == 0 && dz == 0) dx = 1;
            }
            moves[i] = new int[]{dx, dz};
            x += dx; z += dz;
        }
        return moves;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void rebaseChaos100(TestContext context) {
        if (skip(context, "rebaseChaos100", "single", "verify")) return;
        ServerWorld w = flat(context);
        final int EDGE = 16;
        Snapshot[] s0 = new Snapshot[1], sn = new Snapshot[1];
        FrameState[] f0 = new FrameState[1];
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        double[][] pos0 = new double[1][];
        String[] inv0 = new String[1];
        CompletableFuture<RebaseEngine.Result>[] r = new CompletableFuture[1];
        int[][] moves = chaosMoves(100, 0, 0);
        int[] cum = {0, 0};
        List<Step> steps = new ArrayList<>(RebaseFixture.ensure(w, 32, null));
        steps.add(once(() -> {
            f0[0] = state(w);
            int[] base = RebaseFixture.baseChunk(f0[0]);
            player[0] = player(w.getServer(), w, "chaos-player", (base[0] + 8) * 16 + 8.5, RebaseFixture.STAND_Y, (base[1] + 8) * 16 + 8.5);
            player[0].getInventory().setStack(3, new ItemStack(Items.GOLDEN_APPLE, 9));
            pos0[0] = new double[]{player[0].getX(), player[0].getY(), player[0].getZ()};
            inv0[0] = player[0].getInventory().writeNbt(new NbtList()).toString();
        }));
        steps.add(photograph(w, s0, EDGE));
        for (int i = 0; i < moves.length; i++) {
            final int n = i;
            steps.add(rebase(w, moves[n][0], moves[n][1], 0, r, 0));
            steps.add(once(() -> { cum[0] += moves[n][0]; cum[1] += moves[n][1]; }));
            steps.add(photograph(w, sn, EDGE));
            steps.add(once(() -> {
                String at = "after rebase " + (n + 1) + " (" + moves[n][0] + "," + moves[n][1] + "), cumulative (" + cum[0] + "," + cum[1] + ")";
                List<String> d = s0[0].diff(sn[0]);
                context.assertTrue(d.isEmpty(), at + ": checksum changed: " + joined(d));
                int tx = -cum[0] * FrameConstants.SECTOR_BLOCKS, tz = -cum[1] * FrameConstants.SECTOR_BLOCKS;
                List<String> sh = s0[0].shiftDiff(sn[0], tx, 0, tz);
                context.assertTrue(sh.isEmpty(), at + ": not the original shifted by (" + tx + "," + tz + "): " + joined(sh));
                context.assertTrue(state(w).origin().sectorX().equals(f0[0].origin().sectorX().add(java.math.BigInteger.valueOf(cum[0])))
                        && state(w).origin().sectorZ().equals(f0[0].origin().sectorZ().add(java.math.BigInteger.valueOf(cum[1]))), at + ": frame is where the moves say");
                context.assertTrue(player[0].getX() == pos0[0][0] + tx && player[0].getZ() == pos0[0][2] + tz && player[0].getY() == pos0[0][1], at + ": player drifted");
                context.assertTrue(player[0].getInventory().writeNbt(new NbtList()).toString().equals(inv0[0]), at + ": inventory changed");
            }));
        }
        steps.add(once(() -> {
            context.assertTrue(engine(w).completedRebases() >= 100, "all 100 rebases ran");
            disconnect(w.getServer(), player[0]);
        }));
        run(context, steps);
    }

    // ------------------------------------------------------------------ P3.5 (in-process half) fault injection at every boundary

    static final class InjectedFault extends RuntimeException {
        InjectedFault(String boundary) { super("injected fault at boundary " + boundary); }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void rebaseFaultInjection(TestContext context) {
        if (skip(context, "rebaseFaultInjection", "single", "verify")) return;
        ServerWorld w = flat(context);
        final int EDGE = 16;
        Snapshot[] s0 = new Snapshot[1], sn = new Snapshot[1];
        FrameState[] f0 = new FrameState[1];
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        double[][] pos0 = new double[1][];
        CompletableFuture<RebaseEngine.Result>[] r = new CompletableFuture[1];
        int[] net = {0};   // sectors moved so far, net, in X
        List<Step> steps = new ArrayList<>(RebaseFixture.ensure(w, 32, null));
        steps.add(once(() -> {
            f0[0] = state(w);
            int[] base = RebaseFixture.baseChunk(f0[0]);
            player[0] = player(w.getServer(), w, "fault-player", (base[0] + 8) * 16 + 8.5, RebaseFixture.STAND_Y, (base[1] + 8) * 16 + 8.5);
            player[0].getInventory().setStack(1, new ItemStack(Items.BREAD, 4));
            pos0[0] = new double[]{player[0].getX(), player[0].getY(), player[0].getZ()};
        }));
        steps.add(photograph(w, s0, EDGE));
        int commitIndex = java.util.Arrays.asList(dev.kyoki.unbound.frame.FaultInjector.BOUNDARIES).indexOf("committed");
        for (int i = 0; i < dev.kyoki.unbound.frame.FaultInjector.BOUNDARIES.length; i++) {
            final String boundary = dev.kyoki.unbound.frame.FaultInjector.BOUNDARIES[i];
            final boolean afterCommit = i >= commitIndex;
            final int dir = (i % 2 == 0) ? 1 : -1;
            steps.add(once(() -> {
                dev.kyoki.unbound.frame.FaultInjector.arm(name -> { if (name.equals(boundary)) throw new InjectedFault(name); });
                r[0] = engine(w).request(w, dir, 0, 0);
            }));
            steps.add(until(() -> r[0].isDone()));
            steps.add(once(() -> {
                dev.kyoki.unbound.frame.FaultInjector.disarm();
                RebaseEngine.Result res = r[0].join();
                if (boundary.equals("journal-deleted")) context.assertTrue(res.ok(), "a fault after the last step cannot undo a finished rebase: " + res.message());
                else if (afterCommit) context.assertTrue(res.ok(), "a fault at '" + boundary + "' (after the commit point) must roll FORWARD: " + res.message());
                else context.assertTrue(!res.ok(), "a fault at '" + boundary + "' (before the commit point) must roll BACK, but the rebase reported success");
                if (res.ok()) net[0] += dir;
                context.assertTrue(state(w).origin().sectorX().equals(f0[0].origin().sectorX().add(java.math.BigInteger.valueOf(net[0]))),
                        "after a fault at '" + boundary + "' the frame is exactly the old or exactly the new one (net " + net[0] + ")");
                context.assertTrue(!engine(w).busy(w), "no job is left running after '" + boundary + "'");
                context.assertTrue(!java.nio.file.Files.exists(RebaseEngine.dimensionDir(w.getServer(), w.getRegistryKey()).resolve(dev.kyoki.unbound.frame.RebaseJournal.FILE)),
                        "the journal is gone after '" + boundary + "'");
                int tx = -net[0] * FrameConstants.SECTOR_BLOCKS;
                context.assertTrue(player[0].getWorld() == w, "the player is back in the UNBOUND dimension after '" + boundary + "'");
                context.assertTrue(player[0].getX() == pos0[0][0] + tx && player[0].getY() == pos0[0][1] && player[0].getZ() == pos0[0][2],
                        "the player stands at the same logical spot after '" + boundary + "': x " + player[0].getX() + " expected " + (pos0[0][0] + tx));
            }));
            steps.add(photograph(w, sn, EDGE));
            steps.add(once(() -> {
                List<String> d = s0[0].diff(sn[0]);
                context.assertTrue(d.isEmpty(), "after a fault at '" + boundary + "' the checksum changed: " + joined(d));
                List<String> sh = s0[0].shiftDiff(sn[0], -net[0] * FrameConstants.SECTOR_BLOCKS, 0, 0);
                context.assertTrue(sh.isEmpty(), "after a fault at '" + boundary + "' the view is not the original shifted by the net rebase: " + joined(sh));
            }));
        }
        steps.add(once(() -> disconnect(w.getServer(), player[0])));
        run(context, steps);
    }

    // ------------------------------------------------------------------ P3.6 physical bound over a 10^7-block walk

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void physicalBoundHolds(TestContext context) {
        if (skip(context, "physicalBoundHolds", "single", "verify")) return;
        ServerWorld w = flat(context);
        final double LIMIT = 4_194_304.0;                 // 2^22
        final long TARGET = 10_000_000L;
        final double STRIDE = 25_000.0;
        FrameState[] f0 = new FrameState[1];
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        double[] walked = {0}, maxAbs = {0};
        long[] rebases0 = {0};
        int[] viewDistance = {0};
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            viewDistance[0] = w.getServer().getPlayerManager().getViewDistance();
            w.getServer().getPlayerManager().setViewDistance(2);      // the walk crosses fresh ground every tick; keep chunk work small
            f0[0] = state(w);
            player[0] = player(w.getServer(), w, "walker", 0.5, RebaseFixture.STAND_Y, 0.5);
            walked[0] = 0;
            rebases0[0] = engine(w).completedRebases();
        }));
        steps.add(() -> {
            // one stride per tick whenever no rebase is running; track the largest physical coordinate seen on EVERY tick
            if (player[0].getWorld() == w) {
                maxAbs[0] = Math.max(maxAbs[0], Math.max(Math.abs(player[0].getX()), Math.abs(player[0].getZ())));
                if (!engine(w).busy(w) && walked[0] < TARGET) {
                    player[0].networkHandler.requestTeleport(player[0].getX() + STRIDE, player[0].getY(), player[0].getZ(), 0f, 0f);
                    walked[0] += STRIDE;
                    maxAbs[0] = Math.max(maxAbs[0], Math.abs(player[0].getX()));
                }
            }
            return walked[0] >= TARGET && !engine(w).busy(w);
        });
        steps.add(once(() -> {
            context.assertTrue(maxAbs[0] <= LIMIT, "max |physical| over the walk was " + maxAbs[0] + ", bound is " + LIMIT);
            long done = engine(w).completedRebases() - rebases0[0];
            context.assertTrue(done >= 60, "the engine rebased along the way: " + done + " rebases for " + TARGET + " blocks");
            java.math.BigInteger logical = state(w).origin().sectorX().toBigIntegerExact().multiply(java.math.BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS)).add(java.math.BigInteger.valueOf((long) Math.floor(player[0].getX())));
            java.math.BigInteger expected = f0[0].origin().sectorX().toBigIntegerExact().multiply(java.math.BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS)).add(java.math.BigInteger.valueOf((long) (0.5 + walked[0])).subtract(java.math.BigInteger.ZERO));
            context.assertTrue(logical.equals(expected.subtract(java.math.BigInteger.valueOf(0))) || logical.subtract(expected).abs().compareTo(java.math.BigInteger.ONE) <= 0,
                    "logical X is exact after the walk: " + logical + " vs " + expected);
            w.getServer().getPlayerManager().setViewDistance(viewDistance[0]);
            disconnect(w.getServer(), player[0]);
        }));
        run(context, steps, false);   // the walk relies on the automatic trigger
    }
}
