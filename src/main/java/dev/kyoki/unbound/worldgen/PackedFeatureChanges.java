package dev.kyoki.unbound.worldgen;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import net.minecraft.block.BlockState;
import net.minecraft.structure.rule.RuleTest;
import net.minecraft.util.math.BlockPos;

/** Immutable native feature intents; only bounded physical positions use vanilla's packed format. */
final class PackedFeatureChanges extends AbstractList<FeatureIsolation.Change> implements RandomAccess {
    // GenerationWrites freezes one physical chunk at a time. Use its common X/Z
    // prefix and a small identity table. Never look up a state by registry ID.
    private static final int SMALL = 16, LARGE = 64;
    private final int baseX, baseZ;
    private final int[] local;
    private final long[] positions;
    private final BlockState[] states;
    private final RuleTest[] hosts;
    private final int stateMatches;

    private PackedFeatureChanges(Map<BlockPos, BlockState> intent, Map<BlockPos, RuleTest> rules) {
        RuleTest[] guards = null;
        int matches = 0;
        int count = intent.size();
        int[] words = count >= 2 * SMALL && BlockPos.SIZE_BITS_Y == 12 ? new int[count] : null;
        long[] wide = words == null ? new long[count] : null;
        BlockState[] values = new BlockState[words == null ? count : SMALL];
        int x = 0, z = 0, used = 0, slot = 0;
        int index = 0;
        for (var entry : intent.entrySet()) {
            BlockPos pos = Objects.requireNonNull(entry.getKey());
            long packed = pos.asLong();
            if (BlockPos.unpackLongX(packed) != pos.getX() || BlockPos.unpackLongY(packed) != pos.getY()
                    || BlockPos.unpackLongZ(packed) != pos.getZ())
                throw new IllegalArgumentException("Feature write is outside native physical packing");
            if (rules != null && !rules.isEmpty()) {
                RuleTest test = rules.get(pos);
                if (test != null) {
                    if (guards == null) guards = new RuleTest[intent.size()];
                    guards[index] = test;
                    if (test instanceof net.minecraft.structure.rule.BlockStateMatchRuleTest) matches++;
                }
            }
            BlockState state = Objects.requireNonNull(entry.getValue());
            if (words != null) {
                if (index == 0) {
                    x = pos.getX() & ~15;
                    z = pos.getZ() & ~15;
                }
                // Native features typically write runs of the same state.
                if (values[slot] != state) {
                    slot = 0;
                    while (slot < used && values[slot] != state) slot++;
                    if (slot == SMALL && values.length == SMALL && count >= 2 * LARGE)
                        values = Arrays.copyOf(values, LARGE);
                }
                if (slot < values.length && (pos.getX() & ~15) == x && (pos.getZ() & ~15) == z) {
                    if (slot == used) values[used++] = state;
                    // Signed Y in the high 12 bits, then local Z, X and the state slot.
                    words[index++] = pos.getY() << 20 | (pos.getZ() & 15) << 16 | (pos.getX() & 15) << 12 | slot;
                    continue;
                }
                // Mixed owners or many states: widen once, without rereading
                // the caller's map or losing any guard at its original index.
                wide = new long[count];
                BlockState[] expanded = new BlockState[count];
                for (int i = 0; i < index; i++) {
                    int word = words[i];
                    wide[i] = BlockPos.asLong(x | (word >>> 12 & 15), word >> 20, z | (word >>> 16 & 15));
                    expanded[i] = values[word & 4095];
                }
                words = null;
                values = expanded;
            }
            wide[index] = packed;
            values[index++] = state;
        }
        baseX = x;
        baseZ = z;
        local = words;
        positions = wide;
        states = values;
        hosts = guards;
        stateMatches = matches;
    }

    static PackedFeatureChanges copyOf(Map<BlockPos, BlockState> intent) { return copyOf(intent, null); }

    static PackedFeatureChanges copyOf(Map<BlockPos, BlockState> intent, Map<BlockPos, RuleTest> rules) {
        return new PackedFeatureChanges(intent, rules);
    }

    @Override public FeatureIsolation.Change get(int index) {
        Objects.checkIndex(index, size());
        RuleTest host = hosts == null ? null : hosts[index];
        if (local == null) return new FeatureIsolation.Change(BlockPos.fromLong(positions[index]), states[index], host);
        int word = local[index];
        var pos = new BlockPos(baseX | (word >>> 12 & 15), word >> 20, baseZ | (word >>> 16 & 15));
        return new FeatureIsolation.Change(pos, states[word & 4095], host);
    }

    @Override public int size() { return local == null ? positions.length : local.length; }

    /** Charge all exact-state guards as owned, even if the native target already supplied one. */
    long retainedBytes() {
        long coordinates = local == null ? 8L * positions.length : 4L * local.length;
        return 128L + coordinates + 8L * states.length
                + (hosts == null ? 0L : 24L + 8L * hosts.length + 32L * stateMatches);
    }
}
