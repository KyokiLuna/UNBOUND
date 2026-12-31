package dev.kyoki.unbound.worldgen;

import java.util.Arrays;
import net.minecraft.block.BlockState;

/** Immutable final writes of a single ore owner. Each column retains native insertion order. */
final class OreContribution {
    @FunctionalInterface
    interface Host { BlockState at(int x, int y, int z); }

    static final OreContribution EMPTY = new OreContribution();
    private final int[] starts = new int[9], ends = new int[9];
    private final char[] positions;
    private final int[] highY;
    private final BlockState[] states;
    private final byte[] indices;
    private final java.util.BitSet springs, vines, deltas;
    boolean delta(int i) { return deltas != null && deltas.get(i); }
    boolean vine(int i) { return vines != null && vines.get(i); }
    boolean hasVines(int column) {
        if (vines == null) return false;
        int i = vines.nextSetBit(start(column));
        return i >= 0 && i < end(column);
    }
    boolean spring(int i) { return springs != null && springs.get(i); }

    static int column(int dx, int dz) { return (dz + 1) * 3 + dx + 1; }
    int start(int column) { return starts[column]; }
    int end(int column) { return ends[column]; }
    int x(int i) { return positions[i] & 15; }
    int z(int i) { return positions[i] >> 4 & 15; }
    int y(int i) { return highY[index(i)] | (positions[i] >>> 8); }
    BlockState host(int i) { return states[2 * index(i)]; }
    BlockState state(int i) { return states[2 * index(i) + 1]; }
    private int index(int i) { return indices == null ? i : indices[i] & 255; }

    // Include unused slots, array headers, cache entry and conservative uncompressed references.
    long bytes() { return 1024L + 2L * positions.length + 4L * highY.length + 8L * states.length + (indices == null ? 0 : indices.length)
            + (springs == null ? 0 : 64L + springs.size() / 8L)
            + (deltas == null ? 0 : 64L + deltas.size() / 8L)
            + (vines == null ? 0 : 64L + vines.size() / 8L); }

    private OreContribution() {
        springs = vines = deltas = null;
        positions = new char[0];
        highY = new int[0];
        states = new BlockState[0];
        indices = null;
    }

    OreContribution(OreWrites writes, int sourceBottom) {
        // Reserve slices only for actual changes. Preserve first insertion order within each column.
        for (int i = 0; i < writes.size(); i++) {
            if (writes.original(i) != writes.replacement(i))
                ends[column(writes.x(i) >> 4, writes.z(i) >> 4)]++;
        }
        int total = 0;
        for (int c = 0; c < 9; c++) {
            int count = ends[c];
            starts[c] = ends[c] = total;
            total += count;
        }
        positions = new char[total];
        deltas = writes.hasDeltas() ? new java.util.BitSet(total) : null;
        vines = writes.hasVines() ? new java.util.BitSet(total) : null;
        springs = writes.hasSprings() ? new java.util.BitSet(total) : null;
        // Adjacent writes in a vein often share the same host, output and high Y
        // bits. Assign the tuple before scattering each write to its column.
        int capacity = Math.min(total, 256);
        var palette = new BlockState[2 * capacity];
        var heights = new int[capacity];
        byte[] ids = new byte[total];
        int size = 0, last = 0;
        for (int j = 0; j < writes.size(); j++) {
            var before = writes.original(j);
            var after = writes.replacement(j);
            if (before == after) continue;
            int y = writes.y(j) - sourceBottom;
            int upper = y & ~255;
            int id = last;
            if (palette[2 * id] != before || palette[2 * id + 1] != after || heights[id] != upper) {
                id = 0;
                while (id < size && (palette[2 * id] != before || palette[2 * id + 1] != after || heights[id] != upper)) id++;
                if (id == 256) {
                    // Only unusual registries need full arrays. Rewind the private
                    // column cursors and replay the final writes, never world generation.
                    states = new BlockState[2 * total];
                    highY = new int[total];
                    indices = null;
                    writeDirect(writes, sourceBottom);
                    return;
                }
                if (id == size) {
                    palette[2 * id] = before;
                    palette[2 * id + 1] = after;
                    heights[id] = upper;
                    size++;
                }
                last = id;
            }
            int at = append(writes.x(j), y, writes.z(j));
            if (writes.delta(j)) deltas.set(at);
            if (writes.spring(j)) springs.set(at);
            if (writes.vine(j)) vines.set(at);
            ids[at] = (byte)id;
        }
        states = Arrays.copyOf(palette, size * 2);
        highY = Arrays.copyOf(heights, size);
        indices = ids;
    }

    private int append(int x, int y, int z) {
        int i = ends[column(x >> 4, z >> 4)]++;
        // All coordinates are bounded offsets in the native placement chart.
        positions[i] = (char)((y << 8) | ((z & 15) << 4) | (x & 15));
        return i;
    }

    private void writeDirect(OreWrites writes, int sourceBottom) {
        System.arraycopy(starts, 0, ends, 0, starts.length);
        for (int j = 0; j < writes.size(); j++) {
            if (writes.original(j) == writes.replacement(j)) continue;
            int y = writes.y(j) - sourceBottom;
            int i = append(writes.x(j), y, writes.z(j));
            if (writes.delta(j)) deltas.set(i);
            if (writes.spring(j)) springs.set(i);
            if (writes.vine(j)) vines.set(i);
            highY[i] = y & ~255;
            states[2 * i] = writes.original(j);
            states[2 * i + 1] = writes.replacement(j);
        }
    }
}
