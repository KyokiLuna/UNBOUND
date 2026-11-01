package dev.kyoki.unbound.pager;

import static dev.kyoki.unbound.pager.PagerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RegionColdStoreTest {
    @TempDir Path dir;

    @Test void chunksOfOneRegionShareAFileAndDifferentRegionsDoNot() throws IOException {
        try (var store = new RegionColdStore(dir, config(0, 1))) {
            assertEquals(store.regionPath(key(0, 0)), store.regionPath(key(31, 31)));
            assertEquals(store.regionPath(key(-1, -1)), store.regionPath(key(-32, -32)));
            assertNotEquals(store.regionPath(key(31, 0)), store.regionPath(key(32, 0)));
            assertNotEquals(store.regionPath(key(-1, 0)), store.regionPath(key(0, 0)));
        }
    }

    @Test void spacesAreIsolatedAndPathsStayInsideTheRoot() throws IOException {
        var other = new SpaceId("unbound:the_nether");
        var a = key(5, 5); var b = new LogicalChunkKey(other, BigInteger.valueOf(5), BigInteger.valueOf(5));
        try (var store = new RegionColdStore(dir, config(0, 1))) {
            store.write(a, new byte[]{1}, 1);
            assertTrue(store.read(b).isEmpty());
            store.write(b, new byte[]{2}, 1);
            assertArrayEquals(new byte[]{1}, store.read(a).orElseThrow().payload());
            assertArrayEquals(new byte[]{2}, store.read(b).orElseThrow().payload());
            assertNotEquals(store.regionPath(a).getParent().getParent().getParent(), store.regionPath(b).getParent().getParent().getParent());
            assertTrue(store.regionPath(a).startsWith(dir));
        }
    }

    @Test void unrelatedHugeKeysNeverShareAFile() throws IOException {
        var random = new Random(9);
        var seen = new HashSet<Path>();
        try (var store = new RegionColdStore(dir, config(0, 1))) {
            for (int i = 0; i < 2000; i++) {
                var k = key(new BigInteger(333, random), new BigInteger(333, random).negate());
                assertTrue(seen.add(store.regionPath(k)));
            }
        }
    }

    @Test void batchDurabilityStillPersistsOnCloseAndRespectsOpenRegionLimit() throws IOException {
        var cfg = new PagerConfig(0, 2, PagerConfig.Durability.BATCH, 1);
        var random = new Random(8);
        var expected = new HashMap<LogicalChunkKey, byte[]>();
        try (var store = new RegionColdStore(dir, cfg)) {
            for (int i = 0; i < 100; i++) {
                var k = key(i * 64L, 0); byte[] d = payload(random, 100);
                store.write(k, d, 1); expected.put(k, d);
                assertTrue(store.openRegionCount() <= cfg.openRegionLimit(), "dirty BATCH regions must not grow the resident index set");
                assertArrayEquals(d, store.read(k).orElseThrow().payload());
            }
        }
        try (var store = new RegionColdStore(dir, cfg)) {
            for (var e : expected.entrySet()) {
                assertArrayEquals(e.getValue(), store.read(e.getKey()).orElseThrow().payload());
                assertTrue(store.openRegionCount() <= cfg.openRegionLimit());
            }
        }
    }

    @Test void failedDirtyAdmissionSyncKeepsThePreviousIndexUntilRetry() throws IOException {
        var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 1);
        var first = key(0, 0); var second = key(64, 0);
        try (var store = new RegionColdStore(dir, cfg)) {
            store.write(first, new byte[]{4, 5}, 1);
            Path region = store.regionPath(first), backup = region.resolveSibling(region.getFileName() + ".backup");
            Files.move(region, backup); Files.createDirectory(region);
            try {
                assertThrows(IOException.class, () -> store.write(second, new byte[]{6, 7}, 1),
                        "the dirty oldest index cannot be evicted when its fsync fails");
                assertEquals(1, store.openRegionCount());
                assertFalse(Files.exists(store.regionPath(second)), "failed admission must not publish the incoming region");
            } finally {
                Files.delete(region); Files.move(backup, region);
            }
            assertArrayEquals(new byte[]{4, 5}, store.read(first).orElseThrow().payload());
            store.write(second, new byte[]{6, 7}, 1);
            assertEquals(1, store.openRegionCount());
        }
        try (var store = new RegionColdStore(dir, cfg)) {
            assertArrayEquals(new byte[]{4, 5}, store.read(first).orElseThrow().payload());
            assertArrayEquals(new byte[]{6, 7}, store.read(second).orElseThrow().payload());
            assertEquals(1, store.openRegionCount());
        }
    }

    @Test void staleTempsAreCleanedAfterAnUncleanShutdown() throws IOException {
        var k = key(1, 1);
        Path region;
        try (var store = new RegionColdStore(dir, config(0, 1))) { store.write(k, new byte[]{1}, 1); region = store.regionPath(k); }
        Path tmp = region.resolveSibling(region.getFileName() + ".tmp");
        Files.write(tmp, new byte[]{1, 2, 3});
        Files.writeString(dir.resolve("pager.running"), "left behind by a killed process");
        try (var store = new RegionColdStore(dir, config(0, 1))) {
            assertFalse(Files.exists(tmp));
            assertArrayEquals(new byte[]{1}, store.read(k).orElseThrow().payload());
        }
    }

    @Test void closedStoreRefusesWork() throws IOException {
        var store = new RegionColdStore(dir, config(0, 1));
        store.close();
        assertThrows(IllegalStateException.class, () -> store.read(key(0, 0)));
        assertDoesNotThrow(store::close);
    }
}
