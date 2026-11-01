package dev.kyoki.unbound.spatial;

/** Exact ownership of native slime height bands and its original bounded compatibility chart. */
public final class SlimeSpawnRules {
    private SlimeSpawnRules() { }

    /** Only comparisons with 40, 50 and 70 consume this representative; geometry keeps its physical Y. */
    public static int heightBand(VerticalOrigin origin, int physicalY, boolean sourceY) {
        var y = sourceY ? ExactInteger.of(physicalY) : origin.originBlock().add(ExactInteger.of(physicalY));
        // This checked finite representative preserves all three predicates without narrowing the logical axis.
        return y.max(ExactInteger.ZERO).min(ExactInteger.of(70)).intValueExact();
    }

    /** Null selects the canonical exact-address stream; this chart boundary never limits an address. */
    public static GenerationChunkPosition nativeChart(LogicalChunkKey logical) {
        var lo = ExactInteger.of(-PhysicalChunkPosition.LIMIT); var hi = ExactInteger.of(PhysicalChunkPosition.LIMIT);
        if (logical.x().compareTo(lo) < 0 || logical.x().compareTo(hi) >= 0
                || logical.z().compareTo(lo) < 0 || logical.z().compareTo(hi) >= 0) return null;
        return GenerationChunkPosition.project(SimulationOrigin.zero(logical.space()), logical);
    }
}
