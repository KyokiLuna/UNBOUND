package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongIterators;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.util.math.ChunkPos;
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

    /**
     * StructureAccessor:73-80 visits packed references in hash order, while ChunkGenerator:287-291
     * supplies one shared decorator RNG to that entire list of starts. Signed physical chunk X/Z
     * order survives a frame translation; only these bounded positions are unpacked or sorted.
     */
    public static LongIterator references(LongSet positions) {
        if (GenerationContext.current() == null) return positions.iterator();
        long[] ordered = positions.toLongArray();
        LongArrays.quickSort(ordered, (left, right) -> {
            int x = Integer.compare(ChunkPos.getPackedX(left), ChunkPos.getPackedX(right));
            return x != 0 ? x : Integer.compare(ChunkPos.getPackedZ(left), ChunkPos.getPackedZ(right));
        });
        return LongIterators.wrap(ordered);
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
