package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.io.Serializable;
import java.util.NoSuchElementException;

/**
 * Writer-local light work in native FIFO order. A new page never copies queued
 * positions or flags. Reuse one consumed page while a wave is still advancing.
 */
public final class GenerationLightQueue extends LongArrayFIFOQueue {
    public interface Access {
        void unbound$installLightQueues();
    }

    private static final int PAGE_WORDS = 512;

    private static final class Page {
        final long[] words;
        Page previous, next;
        Page(long[] words) { this.words = words; }
    }

    // Inherited array/start are the read page and offset. End indexes the write page.
    // Only the first and last pages can be partially occupied.
    private Page head = new Page(array);
    private Page tail = head;
    private Page spare;
    private int count;

    private GenerationLightQueue() { super(31); }

    public static LongArrayFIFOQueue install(LongArrayFIFOQueue queue) {
        return queue.getClass() == LongArrayFIFOQueue.class && queue.isEmpty()
                ? new GenerationLightQueue() : queue;
    }

    private Page acquire() {
        if (spare == null) return new Page(new long[PAGE_WORDS]);
        Page page = spare;
        spare = null;
        return page;
    }

    @Override public int size() { return count; }

    @Override public void enqueue(long value) {
        if (end == tail.words.length) {
            Page next = acquire();
            tail.next = next;
            next.previous = tail;
            tail = next;
            end = 0;
        }
        tail.words[end++] = value;
        count++;
    }

    @Override public long dequeueLong() {
        if (count == 0) throw new NoSuchElementException();
        long value = array[start++];
        if (--count == 0) clear();
        else if (start == array.length) {
            spare = head;
            head = head.next;
            head.previous = spare.next = null;
            array = head.words;
            start = 0;
        }
        return value;
    }

    @Override public void enqueueFirst(long value) {
        if (count == 0) start = end = array.length;
        if (start == 0) {
            Page first = acquire();
            first.next = head;
            head.previous = first;
            head = first;
            array = first.words;
            start = array.length;
        }
        array[--start] = value;
        count++;
    }

    @Override public long dequeueLastLong() {
        if (count == 0) throw new NoSuchElementException();
        long value = tail.words[--end];
        if (--count == 0) clear();
        else if (end == 0) {
            spare = tail;
            tail = tail.previous;
            tail.next = spare.previous = null;
            end = tail.words.length;
        }
        return value;
    }

    @Override public long firstLong() {
        if (count == 0) throw new NoSuchElementException();
        return array[start];
    }

    @Override public long lastLong() {
        if (count == 0) throw new NoSuchElementException();
        return tail.words[end - 1];
    }

    @Override public void clear() {
        head.next = null;
        tail = head;
        spare = null;
        count = start = end = 0;
    }

    @Override public void trim() { spare = null; }

    int capacity() {
        int words = spare == null ? 0 : spare.words.length;
        for (Page p = head; p != null; p = p.next) words += p.words.length;
        return words;
    }

    // Fastutil's private serializer assumes a single ring. A Java stream must
    // contain exactly the live words, never slack or links to retired pages.
    private Object writeReplace() {
        long[] words = new long[count];
        int offset = 0;
        for (Page p = head; p != null; p = p.next) {
            int from = p == head ? start : 0;
            int size = (p == tail ? end : p.words.length) - from;
            System.arraycopy(p.words, from, words, offset, size);
            offset += size;
        }
        return new Serialized(words);
    }

    private record Serialized(long[] words) implements Serializable {
        private Object readResolve() {
            var queue = new GenerationLightQueue();
            for (long word : words) queue.enqueue(word);
            return queue;
        }
    }
}
