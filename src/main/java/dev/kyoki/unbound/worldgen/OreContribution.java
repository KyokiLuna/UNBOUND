package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

/** Immutable final writes of a single ore owner. Each column retains native insertion order. */
final class OreContribution {
    @FunctionalInterface
    interface Host { BlockState at(int x, int y, int z); }

    static final OreContribution EMPTY = new OreContribution();
    private final int[] starts = new int[9], ends = new int[9];
    private final int[] positions;
    private final BlockState[] states;
    private final byte[] indices;

    static int column(int dx, int dz) { return (dz + 1) * 3 + dx + 1; }
    int start(int column) { return starts[column]; }
    int end(int column) { return ends[column]; }
    int x(int i) { return positions[i] & 15; }
    int z(int i) { return positions[i] >> 4 & 15; }
    int y(int i) { return positions[i] >> 8; }
    BlockState host(int i) { return lookup(2 * i); }
    BlockState state(int i) { return lookup(2 * i + 1); }
    private BlockState lookup(int i) { return states[indices == null ? i : indices[i] & 255]; }

    // Include unused slots, array headers, cache entry and conservative uncompressed references.
    long bytes() { return 1024L + 4L * positions.length + 8L * states.length + (indices == null ? 0 : indices.length); }

    private OreContribution() {
        positions = new int[0];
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
        positions = new int[total];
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
            positions[i] = ((y - sourceBottom) << 8) | ((z & 15) << 4) | (x & 15);
            raw[2 * i] = before;
            raw[2 * i + 1] = entry.getValue();
        }

        var palette = new Reference2IntOpenHashMap<BlockState>();
        palette.defaultReturnValue(-1);
        byte[] ids = new byte[raw.length];
        for (int i = 0; i < raw.length; i++) {
            if (raw[i] == null) continue;
            int id = palette.getInt(raw[i]);
            if (id < 0) {
                id = palette.size();
                if (id == 256) {
                    // Preserve arbitrary modded states and identity checks without truncation.
                    states = raw;
                    indices = null;
                    return;
                }
                palette.put(raw[i], id);
            }
            ids[i] = (byte)id;
        }
        states = new BlockState[palette.size()];
        for (var entry : palette.reference2IntEntrySet()) states[entry.getIntValue()] = entry.getKey();
        indices = ids;
    }
}
