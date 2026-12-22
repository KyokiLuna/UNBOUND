package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.Arrays;
import net.minecraft.block.BlockState;

/** A single private ore owner's sparse overlay. Slots retain first-write order and
 * the original immutable host, even when several recipes change the same block. */
final class OreWrites {
    private final OreContribution.Host host;
    private final Int2IntOpenHashMap slots = new Int2IntOpenHashMap();
    private int[] keys = new int[16];
    private BlockState[] states = new BlockState[32];
    private int lastKey;
    private BlockState lastRead;

    OreWrites(OreContribution.Host host) { this.host = host; }

    // Only local coordinates in the source chart and its one-chunk write halo.
    // Reads outside the halo may still query geometry, but cannot alias an overlay slot.
    private static boolean local(int x, int y, int z) {
        return x >= -16 && x < 32 && z >= -16 && z < 32 && (y << 12 >> 12) == y;
    }
    private static int key(int x, int y, int z) { return (y << 12) | ((z + 16) << 6) | (x + 16); }

    BlockState read(int x, int y, int z) {
        if (!local(x,y,z)) return host.at(x,y,z);
        int key = key(x,y,z);
        int slot = slots.get(key);
        if (slot != 0) return states[2 * slot - 1];
        // Native veins read a candidate immediately before the section write. An
        // intervening exposure check can replace this hint, never the actual result.
        BlockState state = host.at(x,y,z);
        lastKey = key;
        lastRead = state;
        return state;
    }

    BlockState set(int x, int y, int z, BlockState state) {
        if (!local(x,y,z)) throw new IllegalArgumentException("Write outside private ore chart");
        int key = key(x,y,z);
        int slot = slots.get(key);
        if (slot != 0) {
            var previous = states[2 * slot - 1];
            states[2 * slot - 1] = state;
            return previous;
        }
        var before = lastRead != null && lastKey == key ? lastRead : host.at(x,y,z);
        int i = slots.size();
        if (i == keys.length) {
            keys = Arrays.copyOf(keys, 2 * i);
            states = Arrays.copyOf(states, 4 * i);
        }
        slots.put(key, i + 1);
        keys[i] = key;
        states[2 * i] = before;
        states[2 * i + 1] = state;
        return before;
    }

    int size() { return slots.size(); }
    int x(int i) { return (keys[i] & 63) - 16; }
    int y(int i) { return keys[i] >> 12; }
    int z(int i) { return ((keys[i] >> 6) & 63) - 16; }
    BlockState original(int i) { return states[2 * i]; }
    BlockState replacement(int i) { return states[2 * i + 1]; }
    OreContribution freeze(int sourceBottom) {
        return size() == 0 ? OreContribution.EMPTY : new OreContribution(this, sourceBottom);
    }
}
