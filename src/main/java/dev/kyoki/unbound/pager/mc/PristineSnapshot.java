package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.worldgen.GenerationLightSerialization;
import net.minecraft.nbt.NbtByte;
import net.minecraft.nbt.NbtByteArray;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtFloat;
import net.minecraft.nbt.NbtInt;
import net.minecraft.nbt.NbtIntArray;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtLong;
import net.minecraft.nbt.NbtLongArray;
import net.minecraft.nbt.NbtShort;
import net.minecraft.nbt.NbtString;

/**
 * Detached pre-access comparison data. Mutable arrays are copied or use
 * copy-on-write light tags. Keys remain unordered and lists remain positional.
 */
final class PristineSnapshot {
    // Fields alternate key and value. A bare array is an ordered list.
    private record Fields(Object[] pairs) { }
    private static final Object[] EMPTY = new Object[0];
    private static final Fields EMPTY_FIELDS = new Fields(EMPTY);
    private final Fields root;
    final long bytes;

    private PristineSnapshot(Fields root, long bytes) {
        this.root = root;
        this.bytes = bytes;
    }

    static PristineSnapshot capture(NbtCompound nbt, long limit) {
        var builder = new Builder(limit);
        var fields = builder.read(nbt, 0);
        return fields instanceof Fields root ? new PristineSnapshot(root, builder.bytes) : null;
    }

    private static int fieldCount(NbtCompound tag, boolean root) {
        int count = tag.getSize();
        if (root) {
            if (tag.contains("LastUpdate")) count--;
            if (tag.contains(StorageTranslation.STAMP)) count--;
        }
        return count;
    }

    // Unknown tags may retain mutable state across copy(). Save them normally.
    private static boolean supportedLeaf(NbtElement tag) {
        if (tag == null) return false;
        Class<?> type = tag.getClass();
        return type == NbtByte.class || type == NbtShort.class || type == NbtInt.class
                || type == NbtLong.class || type == NbtFloat.class || type == NbtDouble.class
                || type == NbtString.class || type == NbtByteArray.class || type == NbtIntArray.class
                || type == NbtLongArray.class || GenerationLightSerialization.isUniformLightTag(tag);
    }

    private static final class Builder {
        private final long limit;
        private long bytes;

        Builder(long limit) { this.limit = limit; }

        private boolean charge(long size) {
            if (size <= 0 || size > limit - bytes) return false;
            bytes += size;
            return true;
        }

        // Charge the same budget as 1.20.1 NbtCompound and NbtList.getSizeInBytes
        // on the previous canonical copy. Reject oversized inputs before copying arrays.
        Object read(NbtElement tag, int depth) {
            if (tag == null || depth > NbtElement.MAX_DEPTH) return null;
            if (tag instanceof NbtCompound compound) {
                int size = fieldCount(compound, depth == 0);
                if (tag.getClass() != NbtCompound.class || !charge(48L + 64L * size)) return null;
                if (size == 0) return EMPTY_FIELDS;
                var pairs = new Object[size * 2];
                int index = 0;
                for (String key : compound.getKeys()) {
                    if (depth == 0 && (key.equals("LastUpdate") || key.equals(StorageTranslation.STAMP))) continue;
                    if (!key.isEmpty() && !charge(2L * key.length())) return null;
                    Object child = read(compound.get(key), depth + 1);
                    if (child == null) return null;
                    pairs[index++] = key;
                    pairs[index++] = child;
                }
                return new Fields(pairs);
            }
            if (tag instanceof NbtList list) {
                int size = list.size();
                if (tag.getClass() != NbtList.class || !charge(37L + 4L * size)) return null;
                if (size == 0) return EMPTY;
                var elements = new Object[size];
                for (int i = 0; i < size; i++) {
                    elements[i] = read(list.get(i), depth + 1);
                    if (elements[i] == null) return null;
                }
                return elements;
            }
            // Immutable scalars share their value. Mutable array tags and compact
            // uniform light use their native independent copy semantics.
            return supportedLeaf(tag) && charge(tag.getSizeInBytes()) ? tag.copy() : null;
        }
    }

    boolean matches(NbtCompound nbt) {
        return same(root, nbt, true);
    }

    private static boolean same(Object saved, NbtElement current, boolean root) {
        if (saved instanceof Fields fields) {
            Object[] pairs = fields.pairs;
            if (!(current instanceof NbtCompound compound) || current.getClass() != NbtCompound.class
                    || fieldCount(compound, root) != pairs.length / 2) return false;
            for (int i = 0; i < pairs.length; i += 2) {
                if (!same(pairs[i + 1], compound.get((String)pairs[i]), false)) return false;
            }
            return true;
        }
        if (saved instanceof Object[] elements) {
            if (!(current instanceof NbtList list) || current.getClass() != NbtList.class
                    || list.size() != elements.length) return false;
            for (int i = 0; i < elements.length; i++)
                if (!same(elements[i], list.get(i), false)) return false;
            return true;
        }
        return supportedLeaf(current) && saved.equals(current);
    }
}
