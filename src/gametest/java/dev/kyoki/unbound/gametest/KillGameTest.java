package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseGameTest.photograph;
import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FaultInjector;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PlayerReturns;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

/**
 * P3.5: the process is killed (Runtime.halt, no shutdown hooks) at a named boundary inside a rebase; the next lifetime must find a world that is
 * entirely the old frame or entirely the new one, with the player, the blocks and the entities where they were.
 * scripts/rebase_kill.py runs one write/verify pair per boundary with -Dunbound.haltAt=<boundary>.
 */
public class KillGameTest implements FabricGameTest {
    private static final String MARKER = "unbound-kill-marker.txt";
    private static final String SNAP = "unbound-kill-snapshot.txt";
    private static final BigInteger SECTOR = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS);
    private static final int EDGE = 16;

    private static BigDecimal logical(dev.kyoki.unbound.spatial.ExactInteger sector, double physical) {
        return new BigDecimal(sector.toBigIntegerExact().multiply(SECTOR)).add(new BigDecimal(physical));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void killRebase(TestContext context) throws IOException {
        if (skip(context, "killRebase", "killWrite")) return;
        ServerWorld w = flat(context);
        Path root = w.getServer().getSavePath(WorldSavePath.ROOT).normalize();
        forgetPlayer(w.getServer(), "kill-player");
        FrameState f0 = state(w);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        Snapshot[] snap = new Snapshot[1];
        List<Step> steps = new ArrayList<>(RebaseFixture.ensure(w, EDGE, null));
        // The player joins first and the world is given time to finish generating around them: otherwise worldgen completes later (villagers placed by a
        // neighbouring chunk's features, say) and the reference picture would predate entities that are legitimately created afterwards.
        steps.add(once(() -> {
            int[] base = RebaseFixture.baseChunk(f0);
            p[0] = player(w.getServer(), w, "kill-player", (base[0] + EDGE + 6) * 16 + 4.5, RebaseFixture.STAND_Y, (base[1] + 8) * 16 + 4.5);   // outside the photographed square
            p[0].getInventory().setStack(0, new ItemStack(Items.EMERALD, 9));
        }));
        int[] waited = {0};
        steps.add(until(() -> ++waited[0] > 300));
        // Anything that appeared since the fixture was built (villagers, golems from structures) still has AI; freeze it so only the rebase can move things.
        steps.add(lazy(() -> {
            int[] base = RebaseFixture.baseChunk(state(w));
            List<Step> fr = new ArrayList<>(RebaseFixture.load(w, base, EDGE));
            fr.add(once(() -> { RebaseFixture.purgeNatural(w, base); RebaseFixture.freeze(w, base); w.save(null, true, false); }));
            fr.add(RebaseFixture.unload(w, base, EDGE));
            int[] idle = {0};
            fr.add(until(() -> ++idle[0] > 200));   // let the unload write the frozen entities out before anyone looks again
            return fr;
        }));
        steps.add(photograph(w, snap, EDGE));    // first look: lets the square settle after being saved and reloaded
        steps.add(photograph(w, snap, EDGE));    // second look is the reference
        steps.add(once(() -> {
            try {
                snap[0].write(root.resolve(SNAP));
                List<String> m = new ArrayList<>();
                m.add("boundary " + System.getProperty("unbound.haltAt"));
                m.add("from " + f0.toJson());
                m.add("logicalBase " + RebaseFixture.logicalX() + " " + RebaseFixture.logicalZ());
                m.add("x " + logical(f0.origin().sectorX(), p[0].getX()).toPlainString());
                m.add("y " + p[0].getY());
                m.add("z " + logical(f0.origin().sectorZ(), p[0].getZ()).toPlainString());
                m.add("inv " + p[0].getInventory().writeNbt(new NbtList()));
                Files.write(root.resolve(MARKER), m);
                w.getServer().getPlayerManager().saveAllPlayerData();
                w.getServer().save(false, true, true);
            } catch (IOException e) { throw new RuntimeException(e); }
        }));
        // the process dies inside this request; if it does not, the haltAt property was not set and the test must say so
        steps.add(once(() -> engine(w).request(w, 1, -1, 0)));
        steps.add(until(() -> !engine(w).busy(w)));
        steps.add(once(() -> {
            String b = System.getProperty("unbound.haltAt");
            context.assertTrue(false, "the process should have been killed at boundary '" + b + "' but the rebase ran to the end");
        }));
        run(context, steps);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void killRecover(TestContext context) throws IOException {
        if (skip(context, "killRecover", "killVerify")) return;
        ServerWorld w = flat(context);
        Path root = w.getServer().getSavePath(WorldSavePath.ROOT).normalize();
        Map<String, String> m = new HashMap<>();
        for (String line : Files.readAllLines(root.resolve(MARKER))) { int i = line.indexOf(' '); m.put(line.substring(0, i), line.substring(i + 1)); }
        String boundary = m.get("boundary");
        FrameState from = FrameState.fromJson(m.get("from"));
        FrameState now = state(w);
        int commitIdx = java.util.Arrays.asList(FaultInjector.BOUNDARIES).indexOf("committed");
        int idx = java.util.Arrays.asList(FaultInjector.BOUNDARIES).indexOf(boundary);
        context.assertTrue(idx >= 0, "unknown boundary " + boundary);
        boolean committed = idx >= commitIdx;
        if (committed) context.assertTrue(!now.equals(from) && now.origin().sectorX().equals(from.origin().sectorX().add(BigInteger.ONE))
                && now.origin().sectorZ().equals(from.origin().sectorZ().subtract(BigInteger.ONE)), "killed at '" + boundary + "' (after commit): the world is entirely on the NEW frame, got " + now);
        else context.assertTrue(now.equals(from), "killed at '" + boundary + "' (before commit): the world is entirely on the OLD frame, got " + now);

        String[] lb = m.get("logicalBase").split(" ");
        RebaseFixture.adopt(new BigInteger(lb[0]), new BigInteger(lb[1]), EDGE);
        Snapshot[] after = new Snapshot[1];
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            try { RebaseFixture.expectEntities = Snapshot.read(root.resolve(SNAP)).entities.size(); } catch (IOException e) { throw new RuntimeException(e); }
        }));
        // FrameEvents restores JOINs at END_SERVER_TICK, after native player registration.
        // Yield exactly once, even if the player already appears in the destination world.
        steps.add(() -> {
            if (p[0] != null) return true;
            p[0] = connect(w.getServer(), w, "kill-player");
            return false;
        });
        steps.add(() -> {
            Path dir = RebaseEngine.dimensionDir(w.getServer(), w.getRegistryKey());
            context.assertTrue(PlayerReturns.load(dir).get(p[0].getUuid()).isEmpty() && !engine(w).ownsReturn(p[0]),
                    "the first login tick completed and acknowledged the recovered return at " + boundary);
            return true;
        });
        steps.add(once(() -> {
            context.assertTrue(p[0].getWorld() == w, "the player is back in the UNBOUND dimension, not stranded in limbo");
            context.assertTrue(logical(now.origin().sectorX(), p[0].getX()).compareTo(new BigDecimal(m.get("x"))) == 0,
                    "player logical X exact: " + logical(now.origin().sectorX(), p[0].getX()) + " vs " + m.get("x"));
            context.assertTrue(p[0].getY() == Double.parseDouble(m.get("y")), "player Y exact");
            context.assertTrue(logical(now.origin().sectorZ(), p[0].getZ()).compareTo(new BigDecimal(m.get("z"))) == 0, "player logical Z exact");
            context.assertTrue(p[0].getInventory().writeNbt(new NbtList()).toString().equals(m.get("inv")), "inventory exact");
        }));
        steps.add(photograph(w, after, EDGE));
        steps.add(once(() -> {
            try {
                Snapshot before = Snapshot.read(root.resolve(SNAP));
                List<String> d = before.diffLenient(after[0]);
                context.assertTrue(d.isEmpty(), "blocks, entities, structures and POIs are identical to before the kill: " + RebaseGameTest.joined(d));
            } catch (IOException e) { throw new RuntimeException(e); }
            disconnect(w.getServer(), p[0]);
            RebaseFixture.expectEntities = 0;
        }));
        // the engine must still work afterwards
        CompletableFutureHolder h = new CompletableFutureHolder();
        steps.add(once(() -> h.f = engine(w).request(w, 0, 1, 0)));
        steps.add(until(() -> h.f.isDone()));
        steps.add(once(() -> context.assertTrue(h.f.join().ok(), "a fresh rebase works after recovery: " + h.f.join().message())));
        run(context, steps);
    }

    private static final class CompletableFutureHolder { java.util.concurrent.CompletableFuture<dev.kyoki.unbound.frame.RebaseEngine.Result> f; }
}
