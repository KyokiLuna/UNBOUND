package dev.kyoki.unbound.worldgen;

import java.util.AbstractList;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

/** Immutable native feature intents; only bounded physical positions use vanilla's packed format. */
final class PackedFeatureChanges extends AbstractList<FeatureIsolation.Change> implements RandomAccess {
    private final long[] positions;
    private final BlockState[] states;

    private PackedFeatureChanges(Map<BlockPos, BlockState> intent) {
        positions = new long[intent.size()]; states = new BlockState[intent.size()];
        int index = 0;
        for (var entry : intent.entrySet()) {
            BlockPos pos = Objects.requireNonNull(entry.getKey());
            long packed = pos.asLong();
            if (BlockPos.unpackLongX(packed) != pos.getX() || BlockPos.unpackLongY(packed) != pos.getY()
                    || BlockPos.unpackLongZ(packed) != pos.getZ())
                throw new IllegalArgumentException("Feature write is outside native physical packing");
            positions[index] = packed; states[index] = Objects.requireNonNull(entry.getValue()); index++;
        }
    }

    static PackedFeatureChanges copyOf(Map<BlockPos, BlockState> intent) { return new PackedFeatureChanges(intent); }

    @Override public FeatureIsolation.Change get(int index) {
        Objects.checkIndex(index, states.length);
        return new FeatureIsolation.Change(BlockPos.fromLong(positions[index]), states[index]);
    }

    @Override public int size() { return states.length; }

    /** List/header and both array headers, conservatively allowing eight bytes per registry reference. */
    long retainedBytes() { return 112L + 16L * states.length; }
}
