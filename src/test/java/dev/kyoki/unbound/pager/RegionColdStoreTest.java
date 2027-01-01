package dev.kyoki.unbound.pager;

import static dev.kyoki.unbound.pager.PagerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalAnvilAddress;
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

    @Test void regionRecordsMustSurviveShortWritesAndFailOnNoProgress() throws IOException {
        class ShortWriter implements java.nio.channels.WritableByteChannel {
            final java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
            int limit = 3;
            @Override public int write(java.nio.ByteBuffer buf) {
                int count = Math.min(limit, buf.remaining());
                for (int i = 0; i < count; i++) sink.write(buf.get());
                return count;
            }
            @Override public void close() {}
            @Override public boolean isOpen() { return true; }
        }
        var writer = new ShortWriter();
        byte[] record = new byte[1025];
        new Random(7).nextBytes(record);
        RegionLog.writeFully(writer, record);
        assertArrayEquals(record, writer.sink.toByteArray());
        writer.limit = 0;
        assertThrows(IOException.class, () -> RegionLog.writeFully(writer, record));
        assertEquals(record.length, writer.sink.size());
    }

    @Test void shuffledRequestsPreserveSlotsAndReuseAllFourCompactPaths() throws IOException {
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var keys = new LogicalChunkKey[4096];
        var live = new boolean[keys.length];
        var cfg = new PagerConfig(0, 4, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        try (var writer = new RegionColdStore(dir, cfg)) {
            for (int i = 0; i < keys.length; i++) {
                int x = (i & 63) - 32, z = (i >>> 6) - 32;
                keys[i] = key(x, z).inStorageSlab(ExactInteger.ZERO);
                if ((x < 0) == (z < 0) && i % 7 == 0) {
                    live[i] = true;
                    writer.write(keys[i], new byte[]{(byte)x, (byte)z}, 11);
                }
            }
        }
        try (var reader = new RegionColdStore(dir, cfg)) {
            var seen = new boolean[keys.length];
            for (int pass = 0; pass < 4; pass++) {
                long before = bean.getCurrentThreadAllocatedBytes();
                for (int i = 0; i < keys.length; i++) {
                    int index = (i * 1301) & 4095;
                    seen[index] = reader.contains(keys[index]);
                }
                long bytes = bean.getCurrentThreadAllocatedBytes() - before;
                assertArrayEquals(live, seen);
                assertEquals(2, reader.openRegionCount());
                System.out.println("UNBOUND_REGION_SHUFFLE bytes=" + bytes);
                if (pass == 3) assertTrue(bytes < 4096L * 1024, "shuffled probes allocated " + bytes);
            }
        }
    }

    @Test void matchingHashAndBucketNeverAuthorizeAnotherRegion() throws IOException {
        // Increasing X by one region and decreasing Z by 31 cancels in the key hash.
        var a = key(-1, 31).inStorageSlab(ExactInteger.ONE);
        var b = key(31, 31 - 31 * 32).inStorageSlab(ExactInteger.ONE);
        assertEquals(a.regionAddress().region().hashCode(), b.regionAddress().region().hashCode());
        assertNotEquals(a.regionAddress().region(), b.regionAddress().region());
        var cfg = new PagerConfig(0, 2, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        for (int pass = 0; pass < 2; pass++) {
            try (var store = new RegionColdStore(dir, cfg, unused -> "ca".repeat(32))) {
                if (pass == 0) {
                    assertTrue(store.read(b).isEmpty());
                    store.write(a, new byte[]{3}, 11);
                    assertTrue(store.read(b).isEmpty());
                    store.writeUnpublished(b, new byte[]{4}, 11);
                }
                for (int i = 0; i < 8; i++) {
                    assertArrayEquals(new byte[]{4}, store.read(b).orElseThrow().payload());
                    assertArrayEquals(new byte[]{3}, store.read(a).orElseThrow().payload());
                }
                assertEquals(2, store.openRegionCount());
            }
        }
    }

    @Test void compactMissMustObserveNewBucketsAndRejectDamageBeforeAndAfterAdmission() throws IOException {
        var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        var key = key(-1, 31).inStorageSlab(ExactInteger.ZERO);
        var digest = "ac".repeat(32);
        try (var store = new RegionColdStore(dir, cfg, unused -> digest)) {
            assertTrue(store.read(key).isEmpty());
            var bucket = dir.resolve("coordinate-v2/s-f33dcc468a70/ac/ac").resolve(digest);
            Files.createDirectories(bucket.getParent());
            Files.createFile(bucket);
            assertThrows(IOException.class, () -> store.contains(key));
            Files.delete(bucket);
            assertTrue(store.read(key).isEmpty());
            Files.createDirectory(bucket);
            var orphan = Files.createFile(bucket.resolve(UUID.randomUUID() + ".ubr"));
            assertThrows(IOException.class, () -> store.read(key));
            assertThrows(IOException.class, () -> store.write(key, new byte[]{1}, 11));
            Files.delete(orphan);
            Files.delete(bucket);
            assertFalse(store.contains(key));
            var neighbor = key.inStorageSlab(ExactInteger.ONE);
            store.writeUnpublished(neighbor, new byte[]{2}, 11);
            assertFalse(store.contains(key));
            store.write(key, new byte[]{3}, 11);
            assertArrayEquals(new byte[]{2}, store.read(neighbor).orElseThrow().payload());
            assertArrayEquals(new byte[]{3}, store.read(key).orElseThrow().payload());
        }
    }

    @Test void compactPathReuseFollowsNumericIdentityButLegacyKeepsBothSpellings() throws IOException {
        var decimal = ExactInteger.parse("10^4120");
        var paged = ExactInteger.of(BigInteger.TEN.pow(4120));
        assertEquals(decimal, paged);
        assertTrue(decimal.usesCompactDecimal());
        assertFalse(paged.usesCompactDecimal());
        var first = new LogicalChunkKey(SPACE, decimal, ExactInteger.ZERO);
        var second = new LogicalChunkKey(SPACE, paged, ExactInteger.ZERO);
        try (var legacy = new RegionColdStore(dir.resolve("legacy"), config(0, 11))) {
            assertNotEquals(legacy.regionPath(first), legacy.regionPath(second));
        }
        var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        try (var store = new RegionColdStore(dir, cfg)) {
            store.write(first, new byte[]{5}, 11);
            assertArrayEquals(new byte[]{5}, store.read(second).orElseThrow().payload());
            store.write(second, new byte[]{6}, 11);
            assertEquals(store.regionPath(first), store.regionPath(second));
            assertEquals(1, store.openRegionCount());
        }
        try (var reopened = new RegionColdStore(dir, cfg)) {
            assertArrayEquals(new byte[]{6}, reopened.read(second).orElseThrow().payload());
            assertArrayEquals(new byte[]{6}, reopened.read(first).orElseThrow().payload());
        }
    }

    @Test void adjacentCompactProbesRespectPublicationAndEviction() throws IOException {
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var keys = new LogicalChunkKey[1024];
        for (int i = 0; i < keys.length; i++)
            keys[i] = key(-32 + (i & 31), 64 + (i >>> 5)).inStorageSlab(ExactInteger.of(-32769));
        var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        long[] cost = new long[2];
        try (var store = new RegionColdStore(dir, cfg)) {
            for (int state = 0; state < 2; state++) {
                if (state == 1) store.write(keys[42], new byte[]{42}, 11);
                for (int pass = 0; pass < 4; pass++) {
                    int found = 0;
                    long start = System.nanoTime(), before = bean.getCurrentThreadAllocatedBytes();
                    for (int i = 0; i < 4096; i++)
                        if (store.contains(keys[i & 1023])) found++;
                    cost[state] = bean.getCurrentThreadAllocatedBytes() - before;
                    long elapsed = System.nanoTime() - start;
                    assertEquals(4 * state, found);
                    assertEquals(state, store.openRegionCount());
                    System.out.println("UNBOUND_REGION_SCAN open=" + state + " bytes=" + cost[state] + " nanos=" + elapsed);
                }
                if (state == 0) assertFalse(Files.exists(dir.resolve("coordinate-v2")));
            }
            store.delete(keys[42]);
            assertFalse(store.contains(keys[42]));
            store.writeUnpublished(keys[42], new byte[]{43}, 11);
            assertTrue(store.contains(keys[42]));
        }
        try (var store = new RegionColdStore(dir, cfg)) {
            assertArrayEquals(new byte[]{43}, store.read(keys[42]).orElseThrow().payload());
            assertTrue(store.read(keys[42].inStorageSlab(ExactInteger.of(-32768))).isEmpty());
        }
        assertAll(() -> assertTrue(cost[0] < 4096L * 2048, "missing owner allocated " + cost[0]),
                () -> assertTrue(cost[1] < 4096L * 1024, "resident owner allocated " + cost[1]));
    }

    @Test void chunksOfOneRegionShareAFileAndDifferentRegionsDoNot() throws IOException {
        try (var store = new RegionColdStore(dir, config(0, 1))) {
            assertEquals(store.regionPath(key(0, 0)), store.regionPath(key(31, 31)));
            assertEquals(store.regionPath(key(-1, -1)), store.regionPath(key(-32, -32)));
            assertNotEquals(store.regionPath(key(31, 0)), store.regionPath(key(32, 0)));
            assertNotEquals(store.regionPath(key(-1, 0)), store.regionPath(key(0, 0)));
            assertEquals(dir.resolve("s-f33dcc468a70/dd/5b/dd5ba4804e43a3629bb898fc78cb06ae419a0af4d8742013a266a2ac1c407a7f.ubr"),
                    store.regionPath(key(-32, 64)), "the legacy dense filename route is unchanged");
        }
    }

    @Test void symbolicRegionRetainsItsLegacyPathAndExactSlotsAfterEvictionAndReopen() throws IOException {
        var x = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var z = x.negate();
        var first = new LogicalChunkKey(SPACE, x.add(ExactInteger.of(31)), z.subtract(ExactInteger.of(32)));
        var second = new LogicalChunkKey(SPACE, x, z.subtract(ExactInteger.ONE));
        var neighbor = new LogicalChunkKey(SPACE, x.add(ExactInteger.of(32)), second.z());
        String legacyDigest = "eff5c74b2b0606c9fa8cd5716188c7571712158534d3b7f78997bb10bc334a02";
        Path legacyPath = dir.resolve("s-f33dcc468a70/ef/f5/" + legacyDigest + ".ubr");
        // A committed pre-existing file under the pinned symbolic digest and the old slot order.
        RegionLog.open(legacyPath, HexFormat.of().parseHex(legacyDigest)).put(31, new byte[]{1, 2}, 9, true);
        var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 10);
        try (var store = new RegionColdStore(dir, cfg)) {
            assertEquals(legacyPath, store.regionPath(first));
            assertEquals(legacyPath, store.regionPath(second));
            assertArrayEquals(new byte[]{1, 2}, store.read(first).orElseThrow().payload());
            assertEquals(9, store.read(first).orElseThrow().worldgenVersion());
            assertFalse(store.contains(second));
            store.writeUnpublished(second, new byte[]{3, 4}, 10);
            store.write(neighbor, new byte[]{5, 6}, 10);
            assertEquals(1, store.openRegionCount());
        }
        try (var store = new RegionColdStore(dir, cfg)) {
            assertArrayEquals(new byte[]{3, 4}, store.read(second).orElseThrow().payload());
            assertArrayEquals(new byte[]{5, 6}, store.read(neighbor).orElseThrow().payload());
            store.delete(first);
            assertFalse(store.contains(first));
            assertTrue(store.contains(second));
        }
    }

    @Test void compactBucketKeepsCollidingOwnersAndTheirSlotsAcrossEvictionAndReopen() throws IOException {
        var base = ExactInteger.TEN.pow(ExactInteger.TEN.pow(100));
        var first = new LogicalChunkKey(SPACE, base.add(ExactInteger.of(31)), ExactInteger.ONE.negate());
        var second = new LogicalChunkKey(SPACE, first.x().add(ExactInteger.of(32)), first.z());
        var missing = new LogicalChunkKey(SPACE, second.x().add(ExactInteger.of(32)), first.z());
        var compact = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        Path firstPath;
        Path secondPath;
        try (var store = new RegionColdStore(dir, compact, unused -> "ab".repeat(32))) {
            assertTrue(store.read(first).isEmpty());
            assertFalse(Files.exists(dir.resolve("coordinate-v2")), "a read miss does not claim a bucket");
            store.write(first, new byte[]{1}, 11);
            store.writeUnpublished(second, new byte[]{2}, 11);
            assertEquals(1, store.openRegionCount());
            firstPath = store.regionPath(first);
            secondPath = store.regionPath(second);
            assertNotEquals(firstPath, secondPath);
            assertEquals(firstPath.getParent(), secondPath.getParent(), "the forced digests choose one bucket");
            assertTrue(store.read(missing).isEmpty());
            store.delete(missing);
        }
        try (var store = new RegionColdStore(dir, compact, unused -> "ab".repeat(32))) {
            assertEquals(firstPath, store.regionPath(first));
            assertEquals(secondPath, store.regionPath(second));
            assertArrayEquals(new byte[]{1}, store.read(first).orElseThrow().payload());
            assertArrayEquals(new byte[]{2}, store.read(second).orElseThrow().payload());
            store.delete(first);
            assertTrue(store.read(first).isEmpty());
            assertArrayEquals(new byte[]{2}, store.read(second).orElseThrow().payload());
            store.write(first, new byte[]{3}, 11);
            assertEquals(firstPath, store.regionPath(first), "rewrites reuse the original owner");
        }
    }

    @Test void compactBucketRejectsMissingOwnerAndAnotherOwnersBody() throws IOException {
        var compact = new PagerConfig(0, 1, PagerConfig.Durability.SYNC, 11, CoordinateIdentity.COMPACT_NUMERIC);
        var first = key(0, 0);
        var second = key(32, 0);
        Path firstPath;
        Path secondPath;
        try (var store = new RegionColdStore(dir, compact, unused -> "ab".repeat(32))) {
            store.write(first, new byte[]{1}, 11);
            store.write(second, new byte[]{2}, 11);
            firstPath = store.regionPath(first);
            secondPath = store.regionPath(second);
        }
        Files.copy(firstPath, secondPath, StandardCopyOption.REPLACE_EXISTING);
        try (var store = new RegionColdStore(dir, compact, unused -> "ab".repeat(32))) {
            assertThrows(IOException.class, () -> store.read(second), "a colliding region cannot lend its log to another owner");
        }
        String fileName = secondPath.getFileName().toString();
        Files.delete(secondPath.resolveSibling(fileName.substring(0, fileName.length() - 4) + ".owner"));
        try (var store = new RegionColdStore(dir, compact, unused -> "ab".repeat(32))) {
            assertThrows(IOException.class, () -> store.read(second), "orphaned logs fail closed instead of looking absent");
            assertThrows(IOException.class, () -> store.write(second, new byte[]{3}, 11));
        }
    }

    @Test void exactSlabScopesPreserveLegacyHashesAndSeparateNumericRouting() throws IOException {
        var column = key(-1, 31);
        var region = column.regionAddress().region();
        record LegacyHash(SpaceId space, ExactInteger x, ExactInteger z) { }
        assertEquals(new LegacyHash(column.space(), column.x(), column.z()).hashCode(), column.hashCode());
        assertEquals(new LegacyHash(region.space(), region.x(), region.z()).hashCode(), region.hashCode());
        var zero = column.inStorageSlab(ExactInteger.ZERO);
        var above = column.inStorageSlab(ExactInteger.ONE);
        assertNotEquals(column, zero);
        assertEquals(ExactInteger.ZERO, zero.regionAddress().region().storageSlab());
        assertEquals(zero, zero.regionAddress().region().chunk(31, 31));
        var compact = CoordinateIdentity.COMPACT_NUMERIC;
        assertNotEquals(LogicalAnvilAddress.regionDigest(region, compact), LogicalAnvilAddress.regionDigest(zero.regionAddress().region(), compact));
        assertNotEquals(LogicalAnvilAddress.regionDigest(zero.regionAddress().region(), compact),
                LogicalAnvilAddress.regionDigest(above.regionAddress().region(), compact));
        assertThrows(IllegalArgumentException.class, () -> LogicalAnvilAddress.of(zero));
        try (var store = new RegionColdStore(dir, config(0, 1), unused -> "ab".repeat(32))) {
            assertThrows(IllegalArgumentException.class, () -> store.write(zero, new byte[]{1}, 1));
        }
    }

    @Test void compactOwnerSeparatesWholeSlabsWithTheSameHorizontalRegionAndDigest() throws IOException {
        var column = key(-1, 31);
        var base = ExactInteger.TEN.pow(ExactInteger.TEN.pow(100));
        var above = column.inStorageSlab(base);
        var below = column.inStorageSlab(base.negate());
        var zero = column.inStorageSlab(ExactInteger.ZERO);
        var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        Path abovePath;
        Path belowPath;
        try (var store = new RegionColdStore(dir, cfg, unused -> "ab".repeat(32))) {
            store.write(column, new byte[]{1}, 11);
            store.write(zero, new byte[]{2}, 11);
            store.write(above, new byte[]{3}, 11);
            store.writeUnpublished(below, new byte[]{4}, 11);
            assertEquals(1, store.openRegionCount());
            abovePath = store.regionPath(above);
            belowPath = store.regionPath(below);
            assertNotEquals(abovePath, belowPath);
            assertEquals(abovePath.getParent(), belowPath.getParent());
        }
        try (var store = new RegionColdStore(dir, cfg, unused -> "ab".repeat(32))) {
            assertArrayEquals(new byte[]{1}, store.read(column).orElseThrow().payload(), "existing column owners still decode");
            assertArrayEquals(new byte[]{2}, store.read(zero).orElseThrow().payload());
            assertArrayEquals(new byte[]{3}, store.read(above).orElseThrow().payload());
            assertArrayEquals(new byte[]{4}, store.read(below).orElseThrow().payload());
            assertTrue(store.read(column.inStorageSlab(base.add(ExactInteger.ONE))).isEmpty());
            store.delete(zero);
            assertTrue(store.read(zero).isEmpty());
            assertArrayEquals(new byte[]{1}, store.read(column).orElseThrow().payload());
        }
        Files.copy(abovePath, belowPath, StandardCopyOption.REPLACE_EXISTING);
        try (var store = new RegionColdStore(dir, cfg, unused -> "ab".repeat(32))) {
            assertThrows(IOException.class, () -> store.read(below), "same horizontal slots cannot lend logs to another slab owner");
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

    @Test void missingDirtyBodyBlocksEvictionUntilRestored() throws IOException {
        for (var identity : CoordinateIdentity.values()) {
            var cfg = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, identity);
            var first = key(-33, 31);
            if (identity == CoordinateIdentity.COMPACT_NUMERIC)
                first = first.inStorageSlab(ExactInteger.parse("-10^(10^100)-1"));
            var second = key(64, 0);
            Path root = dir.resolve(identity.name());
            try (var store = new RegionColdStore(root, cfg)) {
                store.write(first, new byte[]{41}, 11);
                Path path = store.regionPath(first), backup = root.resolve("held");
                Files.move(path, backup);
                try {
                    assertThrows(IOException.class, () -> store.write(second, new byte[]{42}, 11));
                    assertThrows(IOException.class, store::sync, "failed eviction must keep its dirty region");
                    assertEquals(1, store.openRegionCount());
                    assertEquals(0, regionFiles(root));
                } finally {
                    Files.move(backup, path);
                }
                store.write(second, new byte[]{42}, 11);
                store.sync();
            }
            try (var store = new RegionColdStore(root, cfg)) {
                assertArrayEquals(new byte[]{41}, store.read(first).orElseThrow().payload());
                assertArrayEquals(new byte[]{42}, store.read(second).orElseThrow().payload());
            }
        }
    }

    @Test void truncatedUnpublishedAppendCannotPassTheDurabilityFence() throws IOException {
        for (var mode : PagerConfig.Durability.values()) {
            var cfg = new PagerConfig(0, 1, mode, 11, CoordinateIdentity.COMPACT_NUMERIC);
            var k = key(-1, -32).inStorageSlab(ExactInteger.of(-1));
            var root = dir.resolve(mode.name());
            try (var store = new RegionColdStore(root, cfg)) {
                store.write(k, new byte[]{1}, 11);
                store.sync();
                var path = store.regionPath(k);
                long original = Files.size(path);
                store.writeUnpublished(k, new byte[]{2}, 11);
                var full = Files.readAllBytes(path);
                assertTrue(full.length > original);
                try (var channel = java.nio.channels.FileChannel.open(path, StandardOpenOption.WRITE)) {
                    channel.truncate(original);
                }
                try {
                    assertThrows(IOException.class, () -> store.writeUnpublished(k, new byte[]{3}, 11),
                            "never append across a missing record");
                    assertEquals(original, Files.size(path));
                    assertThrows(IOException.class, store::sync, "a valid old prefix cannot confirm the staged append");
                    assertThrows(IOException.class, store::sync);
                } finally {
                    Files.write(path, full);
                }
                store.sync();
            }
            try (var store = new RegionColdStore(root, cfg)) {
                assertArrayEquals(new byte[]{2}, store.read(k).orElseThrow().payload());
                store.writeUnpublished(k, new byte[]{3}, 11);
                store.delete(k);
                store.sync();
                assertFalse(Files.exists(store.regionPath(k)));
                store.writeUnpublished(k, new byte[]{4}, 11);
                store.sync();
            }
            try (var store = new RegionColdStore(root, cfg)) {
                assertArrayEquals(new byte[]{4}, store.read(k).orElseThrow().payload());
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
