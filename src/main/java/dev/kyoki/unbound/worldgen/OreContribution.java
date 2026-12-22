package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.Arrays;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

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
    long bytes() { return 1024L + 2L * positions.length + 4L * highY.length + 8L * states.length + (indices == null ? 0 : indices.length); }

    private OreContribution() {
        positions = new char[0];
        highY = new int[0];
        states = new BlockState[0];
        indices = null;
    }

    static OreContribution freeze(Long2ObjectLinkedOpenHashMap<BlockState> writes, int sourceBottom, Host host) {
        return writes.isEmpty() ? EMPTY : new OreContribution(writes, sourceBottom, host);
    }

    private OreContribution(Long2ObjectLinkedOpenHashMap<BlockState> writes, int sourceBottom, Host host) {
        // Reserve a contiguous slice per recipient before filtering unchanged blocks.
        var keys = writes.keySet().iterator();
        while (keys.hasNext()) {
            long key = keys.nextLong();
            ends[column(BlockPos.unpackLongX(key) >> 4, BlockPos.unpackLongZ(key) >> 4)]++;
        }
        int total = 0;
        for (int c = 0; c < 9; c++) {
            int count = ends[c];
            starts[c] = ends[c] = total;
            total += count;
        }
        positions = new char[total];
        var upper = new int[total];
        var raw = new BlockState[2 * total];
        var entries = writes.long2ObjectEntrySet().fastIterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            long key = entry.getLongKey();
            int x = BlockPos.unpackLongX(key), y = BlockPos.unpackLongY(key), z = BlockPos.unpackLongZ(key);
            var before = host.at(x, y, z);
            if (before == entry.getValue()) continue;
            int i = ends[column(x >> 4, z >> 4)]++;
            // All coordinates are bounded offsets in the native placement chart.
            positions[i] = (char)(((y - sourceBottom) << 8) | ((z & 15) << 4) | (x & 15));
            upper[i] = (y - sourceBottom) & ~255;
            raw[2 * i] = before;
            raw[2 * i + 1] = entry.getValue();
        }

        // Veins commonly repeat the same host, output and high Y bits for many
        // consecutive positions. Keep one byte per tuple reference, including negative halos.
        int capacity = Math.min(total, 256);
        var palette = new BlockState[2 * capacity];
        var heights = new int[capacity];
        byte[] ids = new byte[total];
        int size = 0, last = 0;
        for (int i = 0; i < total; i++) {
            var before = raw[2 * i];
            if (before == null) continue;
            var after = raw[2 * i + 1];
            int id = last;
            if (palette[2 * id] != before || palette[2 * id + 1] != after || heights[id] != upper[i]) {
                id = 0;
                while (id < size && (palette[2 * id] != before || palette[2 * id + 1] != after || heights[id] != upper[i])) id++;
                if (id == 256) {
                    // Preserve arbitrary modded states and identity checks without truncation.
                    states = raw;
                    highY = upper;
                    indices = null;
                    return;
                }
                if (id == size) {
                    palette[2 * id] = before;
                    palette[2 * id + 1] = after;
                    heights[id] = upper[i];
                    size++;
                }
                last = id;
            }
            ids[i] = (byte)id;
        }
        states = Arrays.copyOf(palette, size * 2);
        highY = Arrays.copyOf(heights, size);
        indices = ids;
    }
}
