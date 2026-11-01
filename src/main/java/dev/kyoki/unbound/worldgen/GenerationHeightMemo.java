package dev.kyoki.unbound.worldgen;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntSupplier;
import net.minecraft.block.BlockState;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import net.minecraft.world.gen.noise.NoiseConfig;

/** Immutable terrain answers confined to one worker's actual native structure-start construction. */
final class GenerationHeightMemo {
    private static final long BUDGET_BYTES = 32L << 10;
    private static final long FIXED_BYTES = 512, ENTRY_BYTES = 256;
    private static final ThreadLocal<State> CURRENT = new ThreadLocal<>();
    private GenerationHeightMemo() { }

    private static final class State {
        final GenerationContext context;
        final Object sampling;
        final boolean canonicalY, isolated;
        final Map<Key, Object> answers = new HashMap<>();
        long retained = FIXED_BYTES;
        State(GenerationContext context) {
            this.context = context; sampling = context.samplingIdentity();
            canonicalY = context.canonicalY(); isolated = GenerationRawSource.active();
        }
        boolean room(long bytes) { return bytes <= BUDGET_BYTES - retained; }
    }

    /** Noise identities are compared by reference; native data objects never define cache equivalence. */
    private record Key(int x, int z, int bottom, int height, int sampledBottom, int sampledHeight,
            Heightmap.Type type, NoiseConfig supplied, NoiseConfig actual) {
        @Override public boolean equals(Object value) {
            return value instanceof Key other && x == other.x && z == other.z && bottom == other.bottom
                    && height == other.height && sampledBottom == other.sampledBottom && sampledHeight == other.sampledHeight
                    && type == other.type && supplied == other.supplied && actual == other.actual;
        }
        @Override public int hashCode() {
            int hash = x; hash = 31 * hash + z; hash = 31 * hash + bottom; hash = 31 * hash + height;
            hash = 31 * hash + sampledBottom; hash = 31 * hash + sampledHeight;
            hash = 31 * hash + System.identityHashCode(type); hash = 31 * hash + System.identityHashCode(supplied);
            return 31 * hash + System.identityHashCode(actual);
        }
    }
    private record Column(int bottom, BlockState[] states) {
        VerticalBlockSample copy() { return new VerticalBlockSample(bottom, states.clone()); }
    }

    static void run(GenerationContext context, Runnable nativeStarts) {
        State previous = CURRENT.get();
        CURRENT.set(new State(context));
        try { nativeStarts.run(); }
        finally { CURRENT.set(previous); }
    }

    private static State current(GenerationContext context) {
        State state = CURRENT.get();
        return state != null && state.context == context && GenerationContext.current() == context
                && context.generator().samplingIdentity() == state.sampling
                && context.canonicalY() == state.canonicalY && GenerationRawSource.active() == state.isolated ? state : null;
    }

    static boolean active(GenerationContext context) { return current(context) != null; }

    static int height(GenerationContext context, int x, int z, Heightmap.Type type, HeightLimitView bounds,
            HeightLimitView sampled, NoiseConfig supplied, NoiseConfig actual, IntSupplier nativeAnswer) {
        State state = current(context);
        if (state == null) return nativeAnswer.getAsInt();
        Key key = new Key(x, z, bounds.getBottomY(), bounds.getHeight(), sampled.getBottomY(), sampled.getHeight(), type, supplied, actual);
        Object known = state.answers.get(key);
        if (known != null) return (Integer)known;
        int result = nativeAnswer.getAsInt();
        if (state.room(ENTRY_BYTES) && state.answers.putIfAbsent(key, result) == null) state.retained += ENTRY_BYTES;
        return result;
    }

    static VerticalBlockSample column(GenerationContext context, int x, int z, HeightLimitView bounds,
            int sampledBottom, int sampledHeight, NoiseConfig supplied, NoiseConfig actual,
            java.util.function.Supplier<VerticalBlockSample> nativeAnswer) {
        State state = current(context);
        if (state == null) return nativeAnswer.get();
        Key key = new Key(x, z, bounds.getBottomY(), bounds.getHeight(), sampledBottom, sampledHeight, null, supplied, actual);
        Object known = state.answers.get(key);
        if (known != null) return ((Column)known).copy();
        VerticalBlockSample result = nativeAnswer.get();
        // Account for the map/key/value, array header, and conservatively eight bytes per immutable block reference.
        long bytes = ENTRY_BYTES + 32L + 8L * sampledHeight;
        if (result != null && sampledHeight > 0 && state.room(bytes)) {
            var owned = new BlockState[sampledHeight];
            for (int i = 0; i < owned.length; i++) owned[i] = result.getState(Math.addExact(sampledBottom, i));
            if (state.answers.putIfAbsent(key, new Column(sampledBottom, owned)) == null) state.retained += bytes;
        }
        return result;
    }

    /** Active stage memory only; no world/context or terrain array survives scope restoration. */
    static long retainedBytes() { var state = CURRENT.get(); return state == null ? 0 : state.retained; }
}
