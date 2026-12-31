package dev.kyoki.unbound.pager;

import static dev.kyoki.unbound.pager.PagerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P2.2: the warm tier obeys its byte budget (LRU) and never loses unflushed data. */
class WarmCacheBudgetTest {
    @TempDir Path dir;

    /** In-memory backing with injectable failures, so loss paths can be provoked deterministically. */
    static final class FlakyBacking implements ColdBacking {
        final Map<LogicalChunkKey, StoredChunk> data = new HashMap<>();
        boolean failWrites;
        int writes;
        int syncs;
        boolean failSync;
        @Override public Optional<StoredChunk> read(LogicalChunkKey key) { return Optional.ofNullable(data.get(key)); }
        @Override public boolean contains(LogicalChunkKey key) { return data.containsKey(key); }
        @Override public void write(LogicalChunkKey key, byte[] payload, int v) throws IOException {
            if (failWrites) throw new IOException("injected write failure");
            writes++; data.put(key, new StoredChunk(payload, v));
        }
        @Override public void delete(LogicalChunkKey key) throws IOException {
            if (failWrites) throw new IOException("injected delete failure");
            data.remove(key);
        }
        @Override public void sync() throws IOException {
            syncs++;
            if (failSync) throw new IOException("injected sync failure");
        }
        @Override public void close() { }
    }

    @Test void budgetIsNeverExceededAfterAnyOperation() throws IOException {
        long budget = 10_000;
        var backing = new FlakyBacking();
        var pager = new Pager(backing, config(budget, 1));
        var random = new Random(10);
        var expected = new HashMap<LogicalChunkKey, byte[]>();
        for (int i = 0; i < 2000; i++) {
            var k = key(random.nextInt(60), random.nextInt(60));
            if (pager.residency(k) == Residency.HOT) {
                var d = payload(random, random.nextInt(3000));
                pager.deactivate(k, d, false);
                expected.put(k, d);
            } else {
                var a = pager.activate(k);
                assertArrayEquals(expected.get(k), a.payload().orElse(null)); // reads see the latest write from any tier
            }
            assertTrue(pager.warmBytes() <= budget, "warm " + pager.warmBytes() + " > " + budget);
        }
        pager.flush();
        for (var e : expected.entrySet()) {
            if (pager.residency(e.getKey()) == Residency.HOT) pager.deactivate(e.getKey(), e.getValue(), false);
        }
        pager.flush();
        for (var e : expected.entrySet()) assertArrayEquals(e.getValue(), backing.data.get(e.getKey()).payload());
    }

    @Test void leastRecentlyUsedEntriesAreEvictedFirst() throws IOException {
        var backing = new FlakyBacking();
        var pager = new Pager(backing, config(300, 1));
        for (int i = 0; i < 3; i++) { var k = key(i, 0); pager.activate(k); pager.deactivate(k, new byte[100], false); }
        assertEquals(300, pager.warmBytes());
        assertTrue(backing.data.isEmpty(), "nothing evicted yet, nothing written yet");
        var k3 = key(3, 0); pager.activate(k3); pager.deactivate(k3, new byte[100], false);
        assertEquals(1, backing.data.size());
        assertTrue(backing.data.containsKey(key(0, 0)), "the oldest entry went to cold");
        assertEquals(Residency.COLD, pager.residency(key(0, 0)));
        assertEquals(Residency.WARM, pager.residency(key(1, 0)));
    }

    @Test void failedEvictionKeepsTheDirtyEntryAndLosesNothing() throws IOException {
        var backing = new FlakyBacking();
        var pager = new Pager(backing, config(150, 1));
        var a = key(0, 0); var b = key(1, 0);
        byte[] da = payload(new Random(1), 100), db = payload(new Random(2), 100);
        pager.activate(a); pager.deactivate(a, da, false);
        backing.failWrites = true;
        pager.activate(b);
        assertThrows(UncheckedIOException.class, () -> pager.deactivate(b, db, false)); // eviction of `a` fails
        assertEquals(Residency.WARM, pager.residency(a));
        assertEquals(Residency.WARM, pager.residency(b));
        assertEquals(200, pager.warmBytes(), "over budget is allowed only while the backing store is failing");
        backing.failWrites = false;
        pager.flush();
        assertArrayEquals(da, backing.data.get(a).payload());
        assertArrayEquals(db, backing.data.get(b).payload());
        // and activation from warm after the failure still returns the data
        assertArrayEquals(da, pager.activate(a).payload().orElseThrow());
    }

    @Test void activatingADirtyWarmEntryMakesItDurableFirst() throws IOException {
        var backing = new FlakyBacking();
        var pager = new Pager(backing, config(1 << 20, 1));
        var k = key(7, 7);
        pager.activate(k); pager.deactivate(k, new byte[]{9, 9}, false);
        assertTrue(backing.data.isEmpty());
        pager.activate(k);                                  // engine takes ownership
        assertArrayEquals(new byte[]{9, 9}, backing.data.get(k).payload()); // durable before it leaves RAM
        assertEquals(0, pager.warmBytes());
    }

    @Test void failedWriteBeforeActivationLeavesTheEntryWarmAndNotHot() throws IOException {
        var backing = new FlakyBacking();
        var pager = new Pager(backing, config(1 << 20, 1));
        var k = key(1, 2);
        pager.activate(k); pager.deactivate(k, new byte[]{1}, false);
        backing.failWrites = true;
        assertThrows(UncheckedIOException.class, () -> pager.activate(k));
        assertEquals(Residency.WARM, pager.residency(k));
        assertEquals(0, pager.hotCount());
        backing.failWrites = false;
        assertArrayEquals(new byte[]{1}, pager.activate(k).payload().orElseThrow());
    }

    @Test void zeroBudgetWritesThroughAndOversizedSingleEntryIsEvictedImmediately() throws IOException {
        var backing = new FlakyBacking();
        var pager = new Pager(backing, config(10, 1));
        var k = key(0, 1);
        pager.activate(k); pager.deactivate(k, new byte[500], false);
        assertEquals(0, pager.warmBytes());
        assertEquals(500, backing.data.get(k).payload().length);
    }

    @Test void realColdStoreHonoursBudgetEndToEnd() throws IOException {
        try (var pager = new Pager(new RegionColdStore(dir, config(5_000, 1)), config(5_000, 1))) {
            var random = new Random(11);
            var expected = new HashMap<LogicalChunkKey, byte[]>();
            for (int i = 0; i < 300; i++) {
                var k = key(random.nextInt(40) - 20, random.nextInt(40) - 20);
                if (pager.residency(k) == Residency.HOT) { var d = payload(random, 200 + random.nextInt(800)); pager.deactivate(k, d, false); expected.put(k, d); }
                else assertArrayEquals(expected.get(k), pager.activate(k).payload().orElse(null));
                assertTrue(pager.warmBytes() <= 5_000);
            }
        }
    }

    @Test void flushPreservesRecentReadsWhenCleaningAnOlderEntry() throws IOException {
        var backing = new FlakyBacking();
        var older = key(1, 0);
        var newer = key(2, 0);
        try (var pager = new Pager(backing, config(2, 1))) {
            pager.activate(older);
            pager.deactivate(older, new byte[]{1}, false);
            pager.store(newer, new byte[]{2});
            pager.flush();
            pager.store(key(3, 0), new byte[]{3});
            assertEquals(Residency.COLD, pager.residency(older));
            assertEquals(Residency.WARM, pager.residency(newer));
            assertArrayEquals(new byte[]{1}, backing.data.get(older).payload());
        }
    }

    @Test void cleanFlushStillSyncsUnpublishedWritesAndRetriesFailedSync() throws IOException {
        var backing = new FlakyBacking();
        try (var pager = new Pager(backing, config(128, 1))) {
            pager.storeUnpublished(key(1, 0), new byte[]{1});
            backing.failSync = true;
            assertThrows(UncheckedIOException.class, pager::flush);
            backing.failSync = false;
            pager.flush();
            assertEquals(2, backing.syncs);
            assertEquals(1, backing.writes);
            pager.flush();
            assertEquals(3, backing.syncs);
        }
        assertEquals(4, backing.syncs);
    }

    @Test void failedFlushRetainsPendingDeleteUntilRetryAndRestoresBudget() throws IOException {
        var backing = new FlakyBacking();
        var removed = key(4, 0);
        var kept = key(5, 0);
        try (var pager = new Pager(backing, config(128, 1))) {
            pager.store(removed, new byte[]{4});
            pager.activate(removed);
            pager.deactivate(removed, new byte[0], true);
            pager.activate(kept);
            pager.deactivate(kept, new byte[]{5, 6}, false);
            backing.failWrites = true;
            assertThrows(UncheckedIOException.class, pager::flush);
            assertEquals(3, pager.warmBytes());
            assertTrue(backing.contains(removed));
            assertTrue(pager.peek(removed).isEmpty());
            backing.failWrites = false;
            pager.flush();
            assertEquals(2, pager.warmBytes());
            assertEquals(1, pager.warmCount());
            assertFalse(backing.contains(removed));
            assertArrayEquals(new byte[]{5, 6}, backing.data.get(kept).payload());
        }
    }
}
