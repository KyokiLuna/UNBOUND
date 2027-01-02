package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Isolated append/drain experiment. One writer, no exposure to game or other mods. */
final class RepairQueue {
    static native int classify(ByteBuffer data, int bottom);
    private final GenerationLightQueue fifo =
            (GenerationLightQueue) GenerationLightQueue.install(new LongArrayFIFOQueue());
    private long base, mask, flags;
    private int words, left, column, offset;
    private boolean pending;

    int stored() { return fifo.size(); }
    int size() { return words; }
    boolean isEmpty() { return words == 0; }
    void enqueue(long value) { fifo.enqueue(value); words++; }

    // Status and data come from the same successful classify call. Checks use
    // the original Java loop so they retain their order relative to sources.
    boolean offer(long section, ByteBuffer data, int status) {
        if (status < 256 || status > 4096) return false;
        if (((words + (pending ? 1 : 0)) & 1) != 0 || (section & ((15L<<38)|(15L<<12)|15L)) != 0
                || data.order()!=ByteOrder.LITTLE_ENDIAN || data.limit()!=4096)
            throw new IllegalArgumentException("bad section");
        fifo.enqueue(section);
        fifo.enqueue(-status);
        if (status < 4096)
            for (int i=3072; i<3584; i+=8) fifo.enqueue(data.getLong(i));
        words += status*2;
        return true;
    }

    long dequeueLong() {
        if (words == 0) throw new java.util.NoSuchElementException();
        words--;
        if (pending) {
            pending=false;
            return flags;
        }
        pending=true;
        if (left==0) {
            base=fifo.dequeueLong();
            flags=fifo.dequeueLong();
            if (flags>=0) return base;
            left=(int)-flags;
            // All-direction SKY source, level 15, with trivial bit clear.
            flags=3071;
            column=0;
            mask=0;
            offset=left==4096 ? 0 : -1;
        }
        left--;
        int cell;
        if (offset>=0) cell=offset++;
        else {
            while (mask==0) {
                mask=fifo.dequeueLong();
                column+=64;
            }
            cell=column-64+Long.numberOfTrailingZeros(mask);
            mask&=mask-1;
            if (left==0)
                while (column<4096) { fifo.dequeueLong(); column+=64; }
        }
        return base | ((long)(cell & 240) << 34) | ((long)(cell & 3840) << 4) | (cell & 15);
    }

    void clear() {
        fifo.clear();
        pending=false;
        words=left=0;
    }
}
