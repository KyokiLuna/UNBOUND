package dev.kyoki.unbound.worldgen;

import java.util.AbstractList;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import net.minecraft.block.BlockState;
import net.minecraft.structure.rule.RuleTest;
import net.minecraft.util.math.BlockPos;

/** Immutable native feature intents; only bounded physical positions use vanilla's packed format. */
final class PackedFeatureChanges extends AbstractList<FeatureIsolation.Change> implements RandomAccess {
    private final long[] positions;
    private final BlockState[] states;
    private final RuleTest[] hosts;
    private final int stateMatches;

    private PackedFeatureChanges(Map<BlockPos, BlockState> intent, Map<BlockPos, RuleTest> rules) {
        RuleTest[] guards = null;
        int matches = 0;
        positions = new long[intent.size()]; states = new BlockState[intent.size()];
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
            positions[index] = packed; states[index] = Objects.requireNonNull(entry.getValue()); index++;
        }
        hosts = guards;
        stateMatches = matches;
    }

    static PackedFeatureChanges copyOf(Map<BlockPos, BlockState> intent) { return copyOf(intent, null); }

    static PackedFeatureChanges copyOf(Map<BlockPos, BlockState> intent, Map<BlockPos, RuleTest> rules) {
        return new PackedFeatureChanges(intent, rules);
    }

    @Override public FeatureIsolation.Change get(int index) {
        Objects.checkIndex(index, states.length);
        return new FeatureIsolation.Change(BlockPos.fromLong(positions[index]), states[index], hosts == null ? null : hosts[index]);
    }

    @Override public int size() { return states.length; }

    /** Charge all exact-state guards as owned, even if the native target already supplied one. */
    long retainedBytes() { return 128L + 16L * states.length + (hosts == null ? 0L : 24L + 8L * hosts.length + 32L * stateMatches); }
}
