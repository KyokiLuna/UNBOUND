package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.state.PositionShifter;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

/**
 * Stamp-based translate-on-read. Everything stored for a chunk is in the physical coordinates of the frame it was written under;
 * the stamp records the physical chunk it was written at. The logical chunk (the storage key) is frame independent, so
 * {@code (readChunk - stampChunk) * 16} is exactly the block shift needed to express the stored data in the current frame.
 * Nothing stored is ever rewritten by a rebase.
 */
public final class StorageTranslation {
    public static final String STAMP = "unbound_wchunk";

    public enum Kind {
        REGION, ENTITIES, POI;

        public static Kind ofDirectory(String name) {
            return switch (name) {
                case "region" -> REGION;
                case "entities" -> ENTITIES;
                case "poi" -> POI;
                default -> throw new IllegalArgumentException("Not a chunk storage directory: " + name);
            };
        }
    }

    private StorageTranslation() { }

    /** Mark {@code nbt} as written at physical chunk (cx, cz) of the current frame. */
    public static void stamp(NbtCompound nbt, int cx, int cz) {
        nbt.putIntArray(STAMP, new int[]{cx, cz});
    }

    /**
     * The chunk the data was written at: its stamp, or for unstamped (pre-Phase-3) data the zero frame's view of the same logical chunk.
     * Returns null when there is no usable origin (treated as "already current").
     */
    public static int[] stampOf(NbtCompound nbt, LogicalChunkKey key, int readX, int readZ) {
        if (nbt.contains(STAMP, NbtElement.INT_ARRAY_TYPE)) {
            int[] s = nbt.getIntArray(STAMP);
            if (s.length == 2) return s;
        }
        try {
            // Legacy data (written by Phase 2 under the zero frame): logical == physical there. Slab spaces never hold legacy data.
            if (key.space().value().contains("/yslab")) return null;
            PhysicalChunkPosition p = SimulationOrigin.zero(key.space()).physicalChunk(key);
            return new int[]{p.x(), p.z()};
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Block shift (dx, dz) that expresses data stamped at {@code stamp} in the frame where the chunk sits at (readX, readZ). */
    public static int[] shiftFor(int[] stamp, int readX, int readZ) {
        if (stamp == null) return new int[]{0, 0};
        return new int[]{Math.multiplyExact(Math.subtractExact(readX, stamp[0]), 16), Math.multiplyExact(Math.subtractExact(readZ, stamp[1]), 16)};
    }

    /** Translate {@code nbt} (as read from the store) into the current frame, in place, and remove the stamp. */
    public static void toCurrent(Kind kind, NbtCompound nbt, LogicalChunkKey key, int readX, int readZ) {
        toCurrent(kind, nbt, key, readX, readZ, key.space().value());
    }

    /** Slab storage keys are not dimension ids; their owner supplies the actual captured dimension. */
    public static void toCurrent(Kind kind, NbtCompound nbt, LogicalChunkKey key, int readX, int readZ, String dimension) {
        int[] shift = shiftFor(stampOf(nbt, key, readX, readZ), readX, readZ);
        nbt.remove(STAMP);
        if (shift[0] == 0 && shift[1] == 0) return;
        switch (kind) {
            case REGION -> PositionShifter.shiftChunk(nbt, shift[0], shift[1], dimension);
            case ENTITIES -> PositionShifter.shiftEntityStorage(nbt, shift[0], shift[1], dimension);
            case POI -> PositionShifter.shiftPoi(nbt, shift[0], shift[1]);
        }
    }

    /** True when reading chunk (readX, readZ) needs no translation, so a raw byte scan is valid. */
    public static boolean isCurrent(NbtCompound nbt, LogicalChunkKey key, int readX, int readZ) {
        int[] s = shiftFor(stampOf(nbt, key, readX, readZ), readX, readZ);
        return s[0] == 0 && s[1] == 0;
    }
}
