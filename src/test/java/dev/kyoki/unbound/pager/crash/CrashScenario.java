package dev.kyoki.unbound.pager.crash;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Deterministic op sequence shared by the crash worker (which applies it) and the verifier (which models it). */
final class CrashScenario {
    static final SpaceId SPACE = new SpaceId("unbound:overworld");
    static final int KEY_SLOTS = 16;
    static final CoordinateIdentity IDENTITY = Boolean.getBoolean("unbound.crash.compact")
            ? CoordinateIdentity.COMPACT_NUMERIC : CoordinateIdentity.LEGACY;

    record Op(int index, int keySlot, boolean pristine, byte[] payload) { }

    private final long seed;
    private final LogicalChunkKey[] keys = new LogicalChunkKey[KEY_SLOTS];

    CrashScenario(long seed) {
        this.seed = seed;
        if (IDENTITY == CoordinateIdentity.COMPACT_NUMERIC) {
            // Keep the six overwrite slots in one owner. Two other owners use
            // precisely the same horizontal slot in the column and opposite slab.
            var slab = ExactInteger.of((seed & 2) == 0 ? -32769 : 32768);
            for (int s = 0; s < 6; s++)
                keys[s] = new LogicalChunkKey(SPACE, ExactInteger.of(s % 3), ExactInteger.of(s / 3), slab);
            keys[6] = new LogicalChunkKey(SPACE, ExactInteger.ZERO, ExactInteger.ZERO);
            keys[7] = keys[6].inStorageSlab(slab.negate());
            var huge = ExactInteger.parse("10^(10^100)");
            for (int s = 8; s < KEY_SLOTS; s++) {
                int width = 7 + 8 * ((s - 8) / 2);
                var edge = ExactInteger.of(BigInteger.valueOf((s & 1) == 0 ? 1 : -1).shiftLeft(width));
                var x = (s & 1) == 0 ? huge : huge.negate();
                keys[s] = new LogicalChunkKey(SPACE, x.add(ExactInteger.of(s)), x.negate(), edge);
            }
            return;
        }
        var r = new Random(seed ^ 0x6b657973L);
        for (int s = 0; s < KEY_SLOTS; s++) {
            keys[s] = s < 6
                    ? new LogicalChunkKey(SPACE, BigInteger.valueOf(s % 3), BigInteger.valueOf(s / 3))      // same region: overwrite/tombstone/compaction
                    : new LogicalChunkKey(SPACE, new BigInteger(60 + r.nextInt(300), r).multiply(r.nextBoolean() ? BigInteger.ONE : BigInteger.ONE.negate()),
                                                 new BigInteger(60 + r.nextInt(300), r).multiply(r.nextBoolean() ? BigInteger.ONE : BigInteger.ONE.negate()));
        }
    }

    LogicalChunkKey key(int slot) { return keys[slot]; }

    Op op(int index) {
        var r = new Random(seed * 1_000_003L + index);
        int slot = r.nextInt(KEY_SLOTS < 8 ? KEY_SLOTS : (r.nextInt(100) < 70 ? 6 : KEY_SLOTS)); // bias to the shared region
        boolean pristine = r.nextInt(100) < 12;
        int pick = r.nextInt(100);
        int len = pick < 60 ? r.nextInt(2_000) : pick < 90 ? 2_000 + r.nextInt(38_000) : 40_000 + r.nextInt(260_000);
        byte[] payload = new byte[len];
        r.nextBytes(payload);
        return new Op(index, slot, pristine, payload);
    }

    /** Model state after applying ops [0, count): slot -> payload (absent = null). */
    Map<Integer, byte[]> modelAfter(int count) {
        Map<Integer, byte[]> state = new HashMap<>();
        for (int i = 0; i < count; i++) apply(state, op(i));
        return state;
    }

    static void apply(Map<Integer, byte[]> state, Op op) {
        if (op.pristine()) state.remove(op.keySlot()); else state.put(op.keySlot(), op.payload());
    }

    List<Integer> slots() { var l = new ArrayList<Integer>(); for (int i = 0; i < KEY_SLOTS; i++) l.add(i); return l; }
}
