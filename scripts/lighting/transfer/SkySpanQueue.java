package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Disposable probe for ChunkLightProvider's append and two-word drain only. */
public final class SkySpanQueue extends LongArrayFIFOQueue {
    public interface Access {
        SkySpanQueue unbound$spans();
    }

    private final GenerationLightQueue fifo;
    private int remaining, descending, upper, ready;
    private long section, position, flags;
    private boolean second, pending;

    public SkySpanQueue(GenerationLightQueue fifo) {
        super(1);
        if (!fifo.isEmpty()) throw new IllegalStateException("expected new writer");
        this.fifo = fifo;
    }

    public int storedWords() { return fifo.size(); }
    @Override public int size() { return ready == 0 ? fifo.size() : ready; }
    @Override public boolean isEmpty() { return ready == 0 && fifo.isEmpty(); }

    @Override public void enqueue(long value) {
        // The engine appends complete position/flag pairs. Until the first
        // compressed record the original FIFO needs no decoder accounting.
        if (ready != 0) ready++;
        fifo.enqueue(value);
    }

    /** Copy the valid Zig prefix before the owner recycles the direct buffer. */
    public void spans(long base, ByteBuffer grid, int offset, int count) {
        if (count < 2 || count > 1536 || offset < 0 || offset > grid.limit() - 4 * count
                || grid.order() != ByteOrder.LITTLE_ENDIAN || ((size() + (pending ? 1 : 0)) & 1) != 0
                || (base & ((15L << 38) | (15L << 12) | 15L)) != 0)
            throw new IllegalArgumentException("bad span batch");
        ready = size();
        fifo.enqueue(base);
        fifo.enqueue(Long.MIN_VALUE | count);
        int events = count;
        int i = 0;
        for (; i + 1 < count; i += 2) {
            long pair = grid.getLong(offset + i * 4);
            fifo.enqueue(pair);
            events += ((int)pair >>> 24) + (int)(pair >>> 56);
        }
        if (i < count) {
            int tail = grid.getInt(offset + i * 4);
            fifo.enqueue(tail);
            events += tail >>> 24;
        }
        ready += events * 2;
    }

    @Override public long dequeueLong() {
        if (ready == 0) return fifo.dequeueLong();
        ready--;
        if (pending) {
            pending = false;
            return flags;
        }
        pending = true;
        if (descending != 0) {
            descending--;
            return --position;
        }
        if (remaining == 0) {
            position = fifo.dequeueLong();
            flags = fifo.dequeueLong();
            if (flags >= 0) return position;
            remaining = (int)flags;
            section = position;
            second = false;
        }
        int value;
        if (second) value = upper;
        else {
            long pair = fifo.dequeueLong();
            value = (int)pair;
            upper = (int)(pair >>> 32);
        }
        second = !second;
        remaining--;
        // The D150 oracle checks each span stays within its aligned physical section.
        position = section | ((long)(value & 15) << 38) | ((long)(value & 240) << 8) | (value >>> 8 & 15);
        flags = value >>> 12 & 1023;
        descending = value >>> 24;
        return position;
    }

    @Override public void clear() {
        fifo.clear();
        pending = second = false;
        remaining = descending = ready = 0;
    }

    @Override public void trim() { fifo.trim(); }
    @Override public long firstLong() { throw new UnsupportedOperationException(); }
    @Override public long lastLong() { throw new UnsupportedOperationException(); }
    @Override public long dequeueLastLong() { throw new UnsupportedOperationException(); }
    @Override public void enqueueFirst(long value) { throw new UnsupportedOperationException(); }
}
