package dev.kyoki.unbound.worldgen;

import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.gen.StructureAccessor;

/** Keeps native structure lookups inside the private region used by the current generation operation. */
public final class GenerationRegion {
    private static final ThreadLocal<Active> CURRENT = new ThreadLocal<>();
    private record Active(ChunkRegion region, StructureAccessor live, StructureAccessor privateAccessor) { }

    private GenerationRegion() { }

    public static <T> T call(ChunkRegion region, Supplier<T> action) {
        Objects.requireNonNull(region);
        StructureAccessor live = region.toServerWorld().getStructureAccessor();
        return scoped(new Active(region, live, live.forRegion(region)), action);
    }

    public static void run(ChunkRegion region, Runnable action) {
        call(region, () -> { action.run(); return null; });
    }

    /** A null result means the ordinary accessor should execute unchanged. Identity prevents recursion. */
    public static StructureAccessor route(StructureAccessor invoked) {
        Active active = CURRENT.get();
        return active != null && invoked == active.live() ? active.privateAccessor() : null;
    }

    /** Package-visible scope kernel permits real accessor identity/restoration tests without a manufactured world. */
    static <T> T withAccessors(StructureAccessor live, StructureAccessor privateAccessor, Supplier<T> action) {
        Objects.requireNonNull(live);
        Objects.requireNonNull(privateAccessor);
        if (live == privateAccessor) throw new IllegalArgumentException("A private generation accessor must be distinct");
        return scoped(new Active(null, live, privateAccessor), action);
    }

    private static <T> T scoped(Active active, Supplier<T> action) {
        Active previous = CURRENT.get();
        CURRENT.set(active);
        try { return action.get(); }
        finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }
}
