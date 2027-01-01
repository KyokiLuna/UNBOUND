package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.HashCommon;
import java.util.Arrays;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;

/** A single private ore owner's sparse overlay. Slots retain first-write order and
 * the original immutable host, even when several recipes change the same block. */
final class OreWrites {
    private final OreContribution.Host host;
    // One-based indices into the ordered keys. No deletions, at most half full.
    private char[] slots = new char[32];
    private int[] wideSlots;
    private int size;
    // Grow the first small page with a sparse owner. Once full, append pages
    // only as needed. The coordinate index can resize without moving states.
    private static final int SHIFT = 9;
    private static final int PAGE = 1 << SHIFT;
    private static final int MASK = PAGE - 1;
    private int capacity = 16;
    private int[][] keys = {new int[16]};
    private BlockState[][] states = {new BlockState[32]};
    private int lastKey, lastBucket;
    private BlockState lastRead;
    private java.util.BitSet springs, vines, retired, deltas;

    OreWrites(OreContribution.Host host) { this.host = host; }

    // Only local coordinates in the source chart and its one-chunk write halo.
    // Reads outside the halo may still query geometry, but cannot alias an overlay slot.
    private static boolean local(int x, int y, int z) {
        return x >= -16 && x < 32 && z >= -16 && z < 32 && (y << 12 >> 12) == y;
    }
    private static int key(int x, int y, int z) { return (y << 12) | ((z + 16) << 6) | (x + 16); }

    private int slotAt(int b) { return wideSlots == null ? slots[b] : wideSlots[b]; }

    private void index(int b, int slot) {
        if (wideSlots == null) slots[b] = (char)slot;
        else wideSlots[b] = slot;
    }

    private int bucket(int key) {
        int mask = 2 * capacity - 1;
        int b = HashCommon.mix(key) & mask;
        int slot;
        while ((slot = slotAt(b)) != 0 && keyAt(slot - 1) != key) b = (b + 1) & mask;
        return b;
    }

    private void grow() {
        // Dense native bands tend to fill several thousand slots. Grow only
        // the lookup index fourfold for those two steps. Extra key and state
        // pages still allocate on demand, and wide modded owners double.
        capacity = size == 1024 || size == 4096 ? 4 * size : 2 * size;
        if (capacity <= PAGE) {
            keys[0] = Arrays.copyOf(keys[0], capacity);
            states[0] = Arrays.copyOf(states[0], 2 * capacity);
        } else {
            keys = Arrays.copyOf(keys, capacity >>> SHIFT);
            states = Arrays.copyOf(states, capacity >>> SHIFT);
        }
        // Only the insertion index is compact. Widen before a one-based index
        // could wrap to the empty sentinel, even for unusually dense modded ores.
        if (capacity <= Character.MAX_VALUE) slots = new char[2 * capacity];
        else {
            slots = null;
            wideSlots = new int[2 * capacity];
        }
        // All existing keys are distinct. Rehashing needs no equality lookup.
        int mask = 2 * capacity - 1;
        for (int j = 0; j < size; j++) {
            int b = HashCommon.mix(keyAt(j)) & mask;
            while (slotAt(b) != 0) b = (b + 1) & mask;
            index(b, j + 1);
        }
    }

    BlockState read(int x, int y, int z) {
        if (!local(x,y,z)) return host.at(x,y,z);
        int key = key(x,y,z);
        int bucket = bucket(key);
        int slot = slotAt(bucket);
        if (slot != 0) return current(slot - 1);
        // Native veins read a candidate immediately before the section write. An
        // intervening exposure check can replace this hint, never the actual result.
        BlockState state = host.at(x,y,z);
        lastKey = key;
        lastBucket = bucket;
        lastRead = state;
        return state;
    }

    BlockState set(int x, int y, int z, BlockState state) {
        if (!local(x,y,z)) throw new IllegalArgumentException("Write outside private ore chart");
        int key = key(x,y,z);
        boolean observed = lastRead != null && lastKey == key;
        int bucket = observed ? lastBucket : bucket(key);
        // Only a miss records a hint. Every insertion invalidates it.
        int slot = observed ? 0 : slotAt(bucket);
        if (slot != 0) {
            if (springs != null) springs.clear(slot - 1);
            if (deltas != null) deltas.clear(slot - 1);
            var previous = current(slot - 1);
            if (previous != state) {
                if (vine(slot - 1)) retireStrand(slot - 1);
                if (retired != null) retired.clear(slot - 1);
            }
            states[(slot - 1) >>> SHIFT][2 * ((slot - 1) & MASK) + 1] = state;
            return previous;
        }
        var before = observed ? lastRead : host.at(x,y,z);
        // Any insertion can consume a pending miss's bucket or replace the table.
        lastRead = null;
        int i = size;
        if (i == capacity) {
            grow();
            bucket = bucket(key);
        }
        int page = i >>> SHIFT, offset = i & MASK;
        if (offset == 0 && page != 0) {
            keys[page] = new int[PAGE];
            states[page] = new BlockState[2 * PAGE];
        }
        index(bucket, i + 1);
        keys[page][offset] = key;
        var values = states[page];
        values[2 * offset] = before;
        values[2 * offset + 1] = state;
        size++;
        return before;
    }

    void setDelta(int x, int y, int z, BlockState state) {
        if (state != Blocks.LAVA.getDefaultState() && state != Blocks.MAGMA_BLOCK.getDefaultState())
            throw new IllegalArgumentException("Unexpected delta state");
        set(x, y, z, state);
        if (deltas == null) deltas = new java.util.BitSet();
        deltas.set(slotAt(bucket(key(x, y, z))) - 1);
    }

    boolean hasDeltas() { return deltas != null && !deltas.isEmpty(); }
    boolean delta(int i) { return deltas != null && deltas.get(i); }

    void setFeature(int x, int y, int z, BlockState state, boolean canGrowVines) {
        if (canGrowVines && (vineBody(state) || state.isOf(Blocks.WEEPING_VINES) || state.isOf(Blocks.TWISTING_VINES)))
            setVine(x, y, z, state);
        else set(x, y, z, state);
    }

    private static boolean vineBody(BlockState state) {
        return state.isOf(Blocks.WEEPING_VINES_PLANT) || state.isOf(Blocks.TWISTING_VINES_PLANT);
    }

    void setVine(int x, int y, int z, BlockState state) {
        // Native strands only replace untouched air, in growth order through the terminal stem.
        int next = size;
        set(x, y, z, state);
        if (next == size || !original(next).isAir()) throw new IllegalStateException("Unexpected vine host");
        if (vines == null) vines = new java.util.BitSet();
        vines.set(next);
    }

    boolean hasVines() { return vines != null && !vines.isEmpty(); }
    boolean vine(int i) { return vines != null && vines.get(i); }

    // A later native stem can cut an earlier vine. Keep the partial states visible to
    // native generation until freeze, but never publish an orphan or invent a new tip.
    private void retireStrand(int cut) {
        int first = cut, last = cut;
        while (first > 0 && vine(first - 1) && vineBody(replacement(first - 1)))
            first--;
        while (last + 1 < size && vine(last + 1) && vineBody(replacement(last)))
            last++;
        if (retired == null) retired = new java.util.BitSet();
        retired.set(first, last + 1);
        vines.clear(first, last + 1);
    }

    void scheduleSpring(int x, int y, int z) {
        int slot = local(x, y, z) ? slotAt(bucket(key(x, y, z))) : 0;
        if (slot == 0 || current(slot - 1) != net.minecraft.block.Blocks.LAVA.getDefaultState())
            throw new IllegalStateException("Spring tick without a still lava write");
        if (springs == null) springs = new java.util.BitSet();
        springs.set(slot - 1);
    }

    boolean hasSprings() { return springs != null && !springs.isEmpty(); }
    boolean spring(int i) { return springs != null && springs.get(i); }

    private int keyAt(int i) { return keys[i >>> SHIFT][i & MASK]; }
    private BlockState current(int i) { return states[i >>> SHIFT][2 * (i & MASK) + 1]; }

    int size() { return size; }
    int x(int i) { return (keyAt(i) & 63) - 16; }
    int y(int i) { return keyAt(i) >> 12; }
    int z(int i) { return ((keyAt(i) >> 6) & 63) - 16; }
    BlockState original(int i) { return states[i >>> SHIFT][2 * (i & MASK)]; }
    BlockState replacement(int i) {
        return retired != null && retired.get(i) ? original(i) : current(i);
    }
    OreContribution freeze(int sourceBottom) {
        return size() == 0 ? OreContribution.EMPTY : new OreContribution(this, sourceBottom);
    }
}
