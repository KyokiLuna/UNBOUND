package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.NoSuchElementException;

/**
 * The native light engine drains position/flag pairs, often appending more
 * work while it drains. Keep fastutil's ring and growth, but release a large
 * burst at empty instead of repeatedly copying live work into smaller arrays.
 */
public final class GenerationLightQueue extends LongArrayFIFOQueue {
    public interface Access {
        void unbound$installLightQueues();
    }

    private static final int IDLE_LIMIT = 1024;

    private GenerationLightQueue() {}

    public static LongArrayFIFOQueue install(LongArrayFIFOQueue queue) {
        return queue.getClass() == LongArrayFIFOQueue.class && queue.isEmpty()
                ? new GenerationLightQueue() : queue;
    }

    @Override public long dequeueLong() {
        if (start == end) throw new NoSuchElementException();
        long value = array[start];
        if (++start == length) start = 0;
        if (start == end && length > IDLE_LIMIT) clear();
        return value;
    }

    @Override public void clear() {
        super.clear();
        if (length > IDLE_LIMIT) {
            array = new long[INITIAL_CAPACITY + 1];
            length = array.length;
        }
    }

    int capacity() { return length; }
}
