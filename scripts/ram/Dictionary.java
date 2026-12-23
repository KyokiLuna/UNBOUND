import java.nio.LongBuffer;
import java.util.Arrays;

/** Diagnostic only. One byte per original word, followed by a section-local table. */
final class Dictionary {
    private final long[] sorted = new long[256];
    private final int[] slots = new int[512];
    private final long[] words = new long[223];
    private final long[] indices = new long[32];
    long payload;
    int raw;

    void pack(long[] batch, int n) {
        for (int r = 0; r < n; r++) {
            int base = r * PackBatch.STRIDE + 1;
            batch[base - 1] = encode(batch, base);
        }
    }

    private int encode(long[] data, int base) {
        Arrays.fill(slots, 0);
        Arrays.fill(indices, 0);
        int count = 0;
        for (int i = 0; i < 256; i++) {
            long word = data[base + i];
            int slot = (int)(((word ^ (word >>> 32)) * 0x9e3779b97f4a7c15L) >>> 55);
            while (slots[slot] != 0 && words[slots[slot] - 1] != word) slot = (slot + 1) & 511;
            if (slots[slot] == 0) {
                if (count == words.length) return 0;
                words[count++] = word;
                slots[slot] = count;
            }
            indices[i / 8] |= (long)(slots[slot] - 1) << ((i & 7) * 8);
        }
        System.arraycopy(indices, 0, data, base, 32);
        System.arraycopy(words, 0, data, base + 32, count);
        return count;
    }

    void verify(LongBuffer input, int offset, long[] packed, int base, int count) {
        input.get(offset, sorted, 0, 256);
        Arrays.sort(sorted);
        int unique = 1;
        for (int i = 1; i < 256; i++) if (sorted[i] != sorted[i - 1]) unique++;
        if (count != (unique >= 224 ? 0 : unique)) throw new AssertionError("wrong dictionary size");
        if (count == 0) raw++;
        payload += count == 0 ? 2048 : 256 + count * 8;
        for (int i = 0; i < 256; i++) {
            int index = (int)(packed[base + i / 8] >>> ((i & 7) * 8)) & 255;
            if (count != 0 && index >= count) throw new AssertionError("invalid dictionary index");
            long word = packed[base + (count == 0 ? i : 32 + index)];
            if (word != input.get(offset + i)) throw new AssertionError("word mismatch at " + (offset + i));
        }
    }
}
