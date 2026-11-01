package dev.kyoki.unbound.perf;

/** Test-only callback after native buffer presentation; inactive outside the parity client. */
public final class ParityPresentation {
    private static volatile Runnable callback;

    private ParityPresentation() { }

    public static void register(Runnable presented) {
        if (callback != null) throw new IllegalStateException("Parity presentation callback already registered");
        callback = java.util.Objects.requireNonNull(presented);
    }

    public static void presented() {
        Runnable current = callback;
        if (current != null) current.run();
    }
}
