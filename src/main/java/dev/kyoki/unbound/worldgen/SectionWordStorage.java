package dev.kyoki.unbound.worldgen;

import java.util.Arrays;
import java.util.function.IntConsumer;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.util.collection.PaletteStorage;
import org.apache.commons.lang3.Validate;

/**
 * Exact four-bit block indices. The first 32 longs carry 256 unsigned byte indices
 * into the following dictionary. A full 256-word array always denotes raw storage.
 * Only immutable encoded arrays may be shared. Writes retain the container's normal
 * single-writer contract and the first writable access permanently detaches a copy.
 */
public final class SectionWordStorage implements PaletteStorage {
    private static final int WORDS = 256;
    private static final int HEADER = WORDS / 8;
    private static final int SIZE = WORDS * 16;
    private static final ThreadLocal<Encoder> ENCODER = ThreadLocal.withInitial(Encoder::new);
    private volatile long[] data;

    private SectionWordStorage(long[] encoded) { data = encoded; }

    /** Only at an ownership boundary. The input array is never modified or retained on success. */
    static PaletteStorage compact(PaletteStorage source) {
        if (source.getClass() != PackedIntegerArray.class || source.getSize() != SIZE || source.getElementBits() != 4)
            return source;
        var encoded = ENCODER.get().encode(source.getData());
        return encoded == null ? source : new SectionWordStorage(encoded);
    }

    /** Fixed scratch per worker. Slot zero means empty. Check full words on every collision. */
    private static final class Encoder {
        private final byte[] slots = new byte[512];
        private final long[] buffer = new long[WORDS - 1];

        long[] encode(long[] words) {
            Arrays.fill(slots, (byte)0);
            Arrays.fill(buffer, 0, HEADER, 0L);
            int count = 0;
            for (int i = 0; i < WORDS; i++) {
                long word = words[i];
                int slot = (int)(((word ^ (word >>> 32)) * 0x9e3779b97f4a7c15L) >>> 55);
                int id;
                while ((id = (slots[slot] & 255) - 1) >= 0 && buffer[HEADER + id] != word)
                    slot = (slot + 1) & 511;
                if (id < 0) {
                    if (HEADER + count == buffer.length) return null;
                    id = count++;
                    buffer[HEADER + id] = word;
                    slots[slot] = (byte)count;
                }
                buffer[i >>> 3] |= (long)id << ((i & 7) * 8);
            }
            return Arrays.copyOf(buffer, HEADER + count);
        }
    }

    private static long word(long[] a, int i) {
        if (a.length == WORDS) return a[i];
        int id = (int)(a[i >>> 3] >>> ((i & 7) * 8)) & 255;
        return a[HEADER + id];
    }

    long row(int i) { return word(data, i); }
    int retainedWords() { return data.length; }

    @Override public int getSize() { return SIZE; }
    @Override public int getElementBits() { return 4; }

    @Override public int get(int index) {
        Validate.inclusiveBetween(0L, SIZE - 1, index);
        return (int)(row(index >>> 4) >>> ((index & 15) * 4)) & 15;
    }

    @Override public int swap(int index, int value) {
        Validate.inclusiveBetween(0L, SIZE - 1, index);
        Validate.inclusiveBetween(0L, 15L, value);
        int shift = (index & 15) * 4;
        int i = index >>> 4;
        long original = row(i);
        int previous = (int)(original >>> shift) & 15;
        if (previous != value) getData()[i] = (original & ~(15L << shift)) | ((long)value << shift);
        return previous;
    }

    @Override public void set(int index, int value) { swap(index, value); }

    private static long[] expand(long[] encoded) {
        long[] raw = new long[WORDS];
        for (int i = 0; i < WORDS; i++) raw[i] = word(encoded, i);
        return raw;
    }

    @Override public long[] getData() {
        var a = data;
        if (a.length == WORDS) return a;
        synchronized (this) {
            if (data.length != WORDS) data = expand(data);
            return data;
        }
    }

    /** Packet output reads native words. Its temporary buffer must never become the mutable backing. */
    public long[] packetWords() {
        var a = data;
        return a.length == WORDS ? a : expand(a);
    }

    @Override public PaletteStorage copy() {
        var a = data;
        return a.length == WORDS ? new PackedIntegerArray(4, SIZE, a.clone()) : new SectionWordStorage(a);
    }

    @Override public void forEach(IntConsumer action) {
        for (int i = 0; i < WORDS; i++) {
            long value = row(i);
            for (int j = 0; j < 16; j++, value >>>= 4) action.accept((int)value & 15);
        }
    }

    @Override public void writePaletteIndices(int[] out) {
        var a = data;
        int offset = 0;
        for (int i = 0; i < WORDS; i++) {
            long value = word(a, i);
            for (int j = 0; j < 16; j++, value >>>= 4) out[offset++] = (int)value & 15;
        }
    }
}
