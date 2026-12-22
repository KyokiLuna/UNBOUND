package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.lang.management.ManagementFactory;
import java.util.NoSuchElementException;
import java.util.Random;
import org.junit.jupiter.api.Test;

class GenerationLightQueueTest {
    @Test void drainDoesNotCopyShrinkingLightQueues() {
        var queue = GenerationLightQueue.install(new LongArrayFIFOQueue());
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocations)
                || !allocations.isThreadAllocatedMemoryEnabled()) return;
        long thread = Thread.currentThread().getId();
        for (int batch = 0; batch < 3; batch++) {
            for (int i = 0; i < 131072; i++) {
                queue.enqueue(i);
                queue.enqueue(~(long)i);
            }
            long start = allocations.getThreadAllocatedBytes(thread);
            long mismatch = 0;
            for (int i = 0; i < 131072; i++) {
                mismatch |= queue.dequeueLong() ^ i;
                mismatch |= queue.dequeueLong() ^ ~(long)i;
            }
            long bytes = allocations.getThreadAllocatedBytes(thread) - start;
            assertEquals(0, mismatch);
            assertTrue(queue.isEmpty());
            assertTrue(((GenerationLightQueue) queue).capacity() <= 1024);
            System.out.println("Drain allocation in bytes " + bytes);
            if (batch > 0) assertTrue(bytes < 16384, "draining allocated " + bytes);
        }
    }

    @Test void leaveExistingOrThirdPartyQueuesIntact() {
        var existing = new LongArrayFIFOQueue();
        existing.enqueue(5);
        assertSame(existing, GenerationLightQueue.install(existing));
        assertEquals(5, existing.dequeueLong());
        var custom = new LongArrayFIFOQueue() {};
        assertSame(custom, GenerationLightQueue.install(custom));
    }

    @Test void wrappingInterleavedPropagationMatchesNativeOrder() {
        var queue = GenerationLightQueue.install(new LongArrayFIFOQueue());
        var expected = new LongArrayFIFOQueue();
        var random = new Random(251218);
        for (int batch = 0; batch < 12; batch++) {
            for (int i = 0; i < 32000; i++) {
                if (expected.isEmpty() || random.nextInt(5) < 3) {
                    long pos = random.nextLong(), flags = random.nextLong();
                    expected.enqueue(pos);
                    expected.enqueue(flags);
                    queue.enqueue(pos);
                    queue.enqueue(flags);
                } else {
                    assertEquals(expected.dequeueLong(), queue.dequeueLong());
                    assertEquals(expected.dequeueLong(), queue.dequeueLong());
                }
                assertEquals(expected.size(), queue.size());
                if (!expected.isEmpty()) {
                    assertEquals(expected.firstLong(), queue.firstLong());
                    assertEquals(expected.lastLong(), queue.lastLong());
                }
            }
            while (!expected.isEmpty()) assertEquals(expected.dequeueLong(), queue.dequeueLong());
            assertThrows(NoSuchElementException.class, queue::dequeueLong);
        }
    }
}
