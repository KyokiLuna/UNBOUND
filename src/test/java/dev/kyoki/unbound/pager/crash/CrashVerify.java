package dev.kyoki.unbound.pager.crash;

import dev.kyoki.unbound.pager.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Opens a store a worker was killed in and checks the crash contract. Exit 0 and "OK ..." on success,
 * exit 1 and "FAIL reason" otherwise.
 * args: dir seed lastAcked inflight  (lastAcked = -1 if no op finished; inflight = -1 if none was running)
 */
public final class CrashVerify {
    public static void main(String[] args) {
        try {
            System.out.println(verify(Path.of(args[0]), Long.parseLong(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3])));
        } catch (Throwable t) {
            System.out.println("FAIL " + t);
            t.printStackTrace(System.out);
            System.exit(1);
        }
    }

    static String verify(Path dir, long seed, int lastAcked, int inflight) throws Exception {
        var scenario = new CrashScenario(seed);
        Map<Integer, byte[]> acked = scenario.modelAfter(lastAcked + 1);
        Map<Integer, byte[]> withInflight = null;
        int inflightSlot = -1;
        if (inflight >= 0) {
            withInflight = scenario.modelAfter(lastAcked + 1);
            var op = scenario.op(inflight);
            CrashScenario.apply(withInflight, op);
            inflightSlot = op.keySlot();
        }
        var cfg = new PagerConfig(0, 8, PagerConfig.Durability.SYNC, 1, CrashScenario.IDENTITY);
        int newer = 0;
        try (var pager = new Pager(new RegionColdStore(dir, cfg), cfg)) {   // recovery must complete
            for (int slot : scenario.slots()) {
                var key = scenario.key(slot);
                var read = pager.activate(key).payload().orElse(null);
                boolean matchesOld = Arrays.equals(read, acked.get(slot));
                boolean matchesNew = slot == inflightSlot && Arrays.equals(read, withInflight.get(slot));
                if (!matchesOld && !matchesNew)
                    throw new AssertionError("slot " + slot + ": neither the complete old nor the complete new value (read " + (read == null ? "absent" : read.length + " bytes")
                            + "; old " + (acked.get(slot) == null ? "absent" : acked.get(slot).length + " bytes")
                            + (slot == inflightSlot ? "; new " + (withInflight.get(slot) == null ? "absent" : withInflight.get(slot).length + " bytes") : "")
                            + "; lastAcked=" + lastAcked + " inflight=" + inflight + ")");
                if (!matchesOld) newer++;
                pager.deactivate(key, read == null ? new byte[0] : read, read == null);
            }
            // the store must remain writable and consistent after recovery
            var probe = scenario.key(0);
            pager.activate(probe);
            pager.deactivate(probe, new byte[]{42, 42}, false);
            pager.flush();
        }
        int files = 0;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk.filter(f -> f.toString().endsWith(".ubr"))::iterator) {
                files++;
                if (!Files.isReadable(p)) throw new AssertionError("unreadable region " + p);
            }
        }
        try (var pager = new Pager(new RegionColdStore(dir, cfg), cfg)) {
            var probe = scenario.key(0);
            if (!Arrays.equals(pager.activate(probe).payload().orElse(null), new byte[]{42, 42})) throw new AssertionError("post-recovery write lost");
        }
        return "OK newer=" + newer + " regions=" + files + " identity=" + cfg.coordinateIdentity().serializedName();
    }
}
