package dev.kyoki.unbound.worldgen;

import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;
import net.minecraft.util.thread.LockHelper;

/**
 * One independent misuse detector per vanilla palette. An uncontended
 * acquire/release needs only one volatile slot. The first collision
 * permanently promotes this palette to the native two-thread crash path.
 */
public final class PaletteGuard {
    private static final String NAME = "PalettedContainer";
    // Identity token only. Never invoke lock or unlock on this shared instance.
    private static final LockHelper HELD = new LockHelper(NAME);
    private static final AtomicReferenceFieldUpdater<PaletteGuard, LockHelper> STATE =
            AtomicReferenceFieldUpdater.newUpdater(PaletteGuard.class, LockHelper.class, "state");
    private volatile LockHelper state;

    public static LockHelper placeholder() { return HELD; }

    public void lock() {
        for (;;) {
            if (STATE.compareAndSet(this, null, HELD)) return;
            LockHelper current = state;
            if (current == null) continue;
            if (current == HELD) {
                // Mirror the existing owner's permit before publishing. The
                // owner either released first (retry) or releases this exact
                // helper. Native unlock is allowed from another thread.
                current = new LockHelper(NAME);
                current.lock();
                if (!STATE.compareAndSet(this, HELD, current)) continue;
            }
            current.lock();
            return;
        }
    }

    public void unlock() {
        if (STATE.compareAndSet(this, HELD, null)) return;
        LockHelper current = state;
        if (current == null || current == HELD) throw new IllegalStateException("Unpaired palette unlock");
        current.unlock();
    }
}
