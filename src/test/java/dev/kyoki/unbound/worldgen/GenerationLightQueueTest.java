package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.management.ManagementFactory;
import java.util.NoSuchElementException;
import java.util.Random;
import org.junit.jupiter.api.Test;

class GenerationLightQueueTest {
    @Test void drainDoesNotCopyShrinkingLightQueues() {
        var queue = GenerationLightQueue.install(new LongArrayFIFOQueue());
        var bean = ManagementFactory.getThreadMXBean();
        var allocations = assertInstanceOf(com.sun.management.ThreadMXBean.class, bean);
        assertTrue(allocations.isThreadAllocatedMemoryEnabled());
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

    @Test void expansionChargesTheNewWorkOnlyAndReleasesItOnClear() {
        var queue = (GenerationLightQueue) GenerationLightQueue.install(new LongArrayFIFOQueue());
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long thread = Thread.currentThread().getId();
        int words = 2 * 131072;
        for (int batch = 0; batch < 4; batch++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < words; i++) queue.enqueue(i);
            long bytes = bean.getThreadAllocatedBytes(thread) - before;
            System.out.println("Growth allocation in bytes " + bytes);
            assertEquals(words, queue.size());
            if (batch > 0) assertTrue(bytes * 10 <= 11L * words * Long.BYTES, "growth allocated " + bytes);
            queue.clear();
            assertTrue(queue.isEmpty());
            assertTrue(queue.capacity() <= 1024);
        }
    }

    @Test void advancingWaveReusesConsumedPages() {
        var queue = (GenerationLightQueue) GenerationLightQueue.install(new LongArrayFIFOQueue());
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long thread = Thread.currentThread().getId();
        int width = 521;
        for (int i = 0; i < width; i++) {
            queue.enqueue(i);
            queue.enqueue(~(long)i);
        }
        long mismatch = 0;
        for (int batch = 0; batch < 3; batch++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = batch * 131072; i < (batch + 1) * 131072; i++) {
                mismatch |= queue.dequeueLong() ^ i;
                mismatch |= queue.dequeueLong() ^ ~(long)i;
                queue.enqueue(i + width);
                queue.enqueue(~(long)(i + width));
            }
            long bytes = bean.getThreadAllocatedBytes(thread) - before;
            assertEquals(0, mismatch);
            assertEquals(width * 2, queue.size());
            if (batch > 0) assertTrue(bytes < 16384, "steady wave allocated " + bytes);
        }
    }

    @Test void bothEndsTrimAndSerializationPreservePendingWork() throws Exception {
        var queue = (GenerationLightQueue) GenerationLightQueue.install(new LongArrayFIFOQueue());
        var control = new LongArrayFIFOQueue();
        var random = new Random(123);
        for (int i = 0; i < 100_000; i++) {
            long word = random.nextLong();
            switch (control.isEmpty() ? 0 : random.nextInt(6)) {
                case 0, 1 -> { queue.enqueue(word); control.enqueue(word); }
                case 2, 3 -> { queue.enqueueFirst(word); control.enqueueFirst(word); }
                case 4 -> assertEquals(control.dequeueLastLong(), queue.dequeueLastLong());
                default -> assertEquals(control.dequeueLong(), queue.dequeueLong());
            }
            if (i % 7001 == 0) queue.trim();
            assertEquals(control.size(), queue.size());
            if (!control.isEmpty()) {
                assertEquals(control.firstLong(), queue.firstLong());
                assertEquals(control.lastLong(), queue.lastLong());
            }
        }
        var raw = new ByteArrayOutputStream();
        try (var output = new ObjectOutputStream(raw)) { output.writeObject(queue); }
        GenerationLightQueue restored;
        try (var input = new ObjectInputStream(new ByteArrayInputStream(raw.toByteArray()))) {
            restored = assertInstanceOf(GenerationLightQueue.class, input.readObject());
        }
        while (!control.isEmpty()) {
            long expected = control.dequeueLastLong();
            assertEquals(expected, queue.dequeueLastLong());
            assertEquals(expected, restored.dequeueLastLong());
        }
        assertThrows(NoSuchElementException.class, restored::lastLong);
        assertThrows(NoSuchElementException.class, restored::firstLong);
        assertThrows(NoSuchElementException.class, restored::dequeueLastLong);
        assertTrue(restored.capacity() <= 1024);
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
