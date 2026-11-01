package dev.kyoki.unbound.pager.mc;

import net.minecraft.util.math.ChunkPos;

/** Nine live identities only; a retained proof never keeps a chunk or a world alive. */
public final class CanonicalLightInputs {
    private CanonicalLightInputs() { }
    public record State(Object geometry, boolean authority) {
        public State { java.util.Objects.requireNonNull(geometry); }
    }
    @FunctionalInterface public interface Source { State loaded(int x, int z); }
    public static final class Snapshot {
        private final int x, z;
        private final Object[] tokens;
        private final boolean trusted;
        private Snapshot(int x, int z, Object[] tokens, boolean trusted) { this.x = x; this.z = z; this.tokens = tokens; this.trusted = trusted; }
        public boolean unchanged(Source source) {
            if (!trusted) return false;
            int index = 0;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++, index++) {
                State current = source.loaded(x + dx, z + dz);
                if (tokens[index] != null && (current == null || current.geometry() != tokens[index])) return false;
                if (current != null && !current.authority()) return false;
            }
            return true;
        }
    }
    /** Null means no live FULL owner; deterministic, unfinished Proto inputs are not player edits. */
    public static Snapshot capture(ChunkPos center, Source source) {
        var tokens = new Object[9]; boolean trusted = true; int index = 0;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++, index++) {
            State current = source.loaded(center.x + dx, center.z + dz);
            if (current == null) continue;
            tokens[index] = current.geometry(); trusted &= current.authority();
        }
        return new Snapshot(center.x, center.z, tokens, trusted);
    }
}
