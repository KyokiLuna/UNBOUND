package dev.kyoki.unbound.worldgen;

import java.util.function.Supplier;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Exact native record hashes, retained only by their owning native sampler's bounded binding memo. */
public final class GenerationDensityHashes {
    private static final ThreadLocal<Memo> CURRENT = new ThreadLocal<>();
    private static final long PRESENT = 1L << 32;
    private GenerationDensityHashes() { }

    /** Unknown routers and callbacks keep every native hash invocation. */
    public static Memo capture(NoiseRouter router) {
        GenerationContext context = GenerationContext.current();
        if (context == null || !context.generator().hasBoundRouter(context, router)
                || !context.generator().tile(context.worldSeed()).nativeChart()) return null;
        return new Memo(router);
    }

    /** The high bit distinguishes a cached zero hash from an ordinary miss without boxing. */
    public static long cached(Object record) {
        Memo memo = CURRENT.get();
        if (memo == null) return 0;
        int slot = slot(record);
        for (int checked = 0; checked < Memo.PROBES; checked++, slot = (slot + 1) & (Memo.SLOTS - 1)) {
            if (memo.records[slot] == record) return PRESENT | Integer.toUnsignedLong(memo.hashes[slot]);
            if (memo.records[slot] == null) break;
        }
        return 0;
    }

    /** Called after the original native hash bytecode, never in place of its first evaluation. */
    public static void remember(Object record, int hash) {
        Memo memo = CURRENT.get();
        if (memo == null) return;
        int slot = slot(record);
        for (int checked = 0; checked < Memo.PROBES; checked++, slot = (slot + 1) & (Memo.SLOTS - 1))
            if (memo.records[slot] == null || memo.records[slot] == record) {
                memo.records[slot] = record;
                memo.hashes[slot] = hash;
                return;
            }
    }

    private static int slot(Object record) {
        int hash = System.identityHashCode(record);
        return (hash ^ hash >>> 16) & (Memo.SLOTS - 1);
    }

    /** A foreign nested binding cannot inherit an enclosing trusted graph's memo. */
    public static <T> T unscoped(Supplier<T> action) {
        Memo previous = CURRENT.get();
        CURRENT.set(null);
        try { return action.get(); }
        finally { CURRENT.set(previous); }
    }

    public static final class Memo {
        private static final int SLOTS = 1024;
        private static final int PROBES = 4;
        // Conservative 8-byte references plus primitive storage, array headers and owner fields.
        private static final long RETAINED_BYTES = 512L + SLOTS * (8L + Integer.BYTES);
        private final NoiseRouter router;
        private final Thread owner = Thread.currentThread();
        private final Object[] records = new Object[SLOTS];
        private final int[] hashes = new int[SLOTS];

        Memo(NoiseRouter router) { this.router = router; }

        /** One sampler's constructor and later climate binding may reuse only their exact source router. */
        public <T> T call(NoiseRouter actual, Supplier<T> action) {
            if (actual != router || Thread.currentThread() != owner) return unscoped(action);
            Memo previous = CURRENT.get();
            CURRENT.set(this);
            try { return action.get(); }
            finally { CURRENT.set(previous); }
        }

        long retainedBytes() { return RETAINED_BYTES; }
    }
}
