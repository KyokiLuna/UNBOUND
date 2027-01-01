package dev.kyoki.unbound.pager.crash;

import dev.kyoki.unbound.pager.*;
import java.nio.file.Path;

/** Child process for scripts/crash_fuzz.py: applies the scenario against a real store until it is killed. */
public final class CrashWorker {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        long seed = Long.parseLong(args[1]);
        int ops = Integer.parseInt(args[2]);
        var scenario = new CrashScenario(seed);
        boolean flushMode = (seed & 1) == 1; // odd seeds: big warm tier + explicit flush per op; even seeds: zero budget (write-through)
        var cfg = new PagerConfig(flushMode ? 8L << 20 : 0, 8, PagerConfig.Durability.SYNC, 1, CrashScenario.IDENTITY);
        var store = new RegionColdStore(dir, cfg);
        var pager = new Pager(store, cfg);
        var out = new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true);
        if (Boolean.getBoolean("unbound.crash.compact")) out.println("IDENTITY " + cfg.coordinateIdentity().serializedName());
        for (int i = 0; i < ops; i++) {
            var op = scenario.op(i);
            var key = scenario.key(op.keySlot());
            long floor = store.appendOnlyFloor(key, op.pristine(), op.payload().length);
            // An unpublished compact owner has no body path. The driver
            // may damage only the tail of a proven append-only operation.
            out.println("B " + i + " " + (floor < 0 ? "-" : store.regionPath(key)) + " " + floor);
            pager.activate(key);
            pager.deactivate(key, op.payload(), op.pristine());
            if (flushMode) pager.flush();
            out.println("A " + i);
            // Lock-step with the parent: it must know exactly which op was running when it kills us.
            int c;
            do { c = System.in.read(); } while (c != '\n' && c != -1);
            if (c == -1) break;
        }
        pager.close();
        out.println("DONE");
    }
}
