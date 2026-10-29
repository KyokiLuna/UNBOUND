package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import java.util.function.Consumer;

/**
 * Named step boundaries of a rebase. Production never arms anything, but the hook itself ships: it is one volatile read per boundary and
 * it is what lets a test (or the kill script, via {@code -Dunbound.haltAt=<boundary>}) stop the process exactly between two steps.
 * Tests that arm a Java-level hook live in src/gametest; only the property-driven halt is reachable from outside.
 */
public final class FaultInjector {
    /** Every boundary, in the order a rebase crosses them. The commit point is between {@link #FLUSHED} and {@link #COMMITTED}. */
    public static final String[] BOUNDARIES = {"journal-written", "players-parked", "forced-cleared", "drained", "flushed", "committed",
            "purged", "forced-restored", "players-restored", "journal-deleted"};

    private static volatile Consumer<String> hook;
    private static final String HALT_AT = System.getProperty("unbound.haltAt");

    private FaultInjector() { }

    public static void arm(Consumer<String> h) { hook = h; }
    public static void disarm() { hook = null; }

    /** Called by the engine immediately after a boundary's step has completed (and, for durable steps, been fsynced). */
    public static void boundary(String name) {
        Consumer<String> h = hook;
        if (h != null) h.accept(name);
        if (HALT_AT != null && HALT_AT.equals(name)) {
            Unbound.LOGGER.error("UNBOUND fault injection: halting the process at boundary '{}'", name);
            Runtime.getRuntime().halt(137); // like kill -9: no shutdown hooks, no flush
        }
    }
}
