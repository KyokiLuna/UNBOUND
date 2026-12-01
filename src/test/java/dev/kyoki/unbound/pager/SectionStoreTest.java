package dev.kyoki.unbound.pager;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalOrigin;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SectionStoreTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void ordinarySectionsSharePlaneRegionsAndNeedNoCoordinateContinuationFiles() throws Exception {
        var key = key(2, -3, 4);
        byte[] payload = {1, 2, 3};
        try (var store = open(4, false)) {
            store.store(key, payload);
            payload[0] = 99;
            assertArrayEquals(new byte[]{1, 2, 3}, store.peek(key).orElseThrow().payload());
            store.store(key(3, -3, 4), new byte[]{8});
            store.flush();
        }
        assertFalse(Files.exists(directory.resolve("coordinates")), "ordinary keys stay inline instead of fsyncing separate identity pages");
        try (var store = open(5, false)) {
            assertArrayEquals(new byte[]{1, 2, 3}, store.peek(key).orElseThrow().payload());
            assertEquals(4, store.peek(key).orElseThrow().worldgenVersion(), "opening a new generator version never silently regenerates edits");
            store.store(key, new byte[]{7});
            assertEquals(5, store.peek(key).orElseThrow().worldgenVersion());
            assertArrayEquals(new byte[]{8}, store.peek(key(3, -3, 4)).orElseThrow().payload());
        }
        try (var paths = Files.walk(directory.resolve("pager"))) {
            assertEquals(3, paths.filter(p -> p.toString().endsWith(".ubr")).count(), "one route, one plane node and one shared X/Z region; no random region for each section");
        }
    }

    @Test void forcedDigestCollisionsCompareCompletePlaneAndSectionIdentities() throws Exception {
        var a = key(2, 0, -3);
        var b = key(2, 1, -3);
        var c = new LogicalSectionKey(new SpaceId("unbound:the_nether"), a.x(), a.y(), a.z());
        try (var store = open(4, true)) {
            store.store(a, new byte[]{1}); store.store(b, new byte[]{2}); store.store(c, new byte[]{3});
            store.store(b, new byte[]{22});
            assertArrayEquals(new byte[]{1}, store.peek(a).orElseThrow().payload());
            assertArrayEquals(new byte[]{22}, store.peek(b).orElseThrow().payload());
            assertArrayEquals(new byte[]{3}, store.peek(c).orElseThrow().payload());
            assertTrue(store.peek(key(2, 8, -3)).isEmpty());
            store.erase(a);
            assertTrue(store.peek(a).isEmpty());
            assertArrayEquals(new byte[]{22}, store.peek(b).orElseThrow().payload());
        }
        try (var store = open(4, true)) {
            assertTrue(store.peek(a).isEmpty());
            assertArrayEquals(new byte[]{22}, store.peek(b).orElseThrow().payload());
            assertArrayEquals(new byte[]{3}, store.peek(c).orElseThrow().payload());
        }
    }

    @Test void symbolicCoordinatesSpillAndReopenWithoutGrowingStorageSpaceNames() throws Exception {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var key = new LogicalSectionKey(SPACE, huge, huge.negate().add(ExactInteger.ONE), huge.add(ExactInteger.of(37)));
        try (var store = open(4, false)) { store.store(key, new byte[]{4, 7}); }
        assertTrue(Files.isDirectory(directory.resolve("coordinates")), "the large exact descriptor uses durable continuation pages");
        try (var store = open(4, false)) {
            assertArrayEquals(new byte[]{4, 7}, store.peek(key).orElseThrow().payload());
            assertTrue(store.peek(new LogicalSectionKey(SPACE, key.x(), key.y().add(ExactInteger.ONE), key.z())).isEmpty());
        }
        try (var paths = Files.walk(directory)) {
            assertTrue(paths.allMatch(p -> p.getFileName().toString().length() < 100));
        }
    }

    @Test void writesFromOverlappingVerticalAndHorizontalWindowsHaveOneDurableOwner() throws Exception {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var before = new SimulationOrigin(SPACE, huge, huge.negate());
        var after = new SimulationOrigin(SPACE, huge.add(ExactInteger.ONE), huge.negate());
        var y = new VerticalOrigin(huge.negate(), 7);
        var a = LogicalSectionKey.inFrame(before, y, 17, -4, 19);
        var b = LogicalSectionKey.inFrame(after, y.shiftedPages(1), 17 - FrameConstants.SECTOR_CHUNKS, -20, 19);
        assertEquals(a, b);
        try (var store = open(4, false)) {
            store.store(a, new byte[]{1, 2});
            assertArrayEquals(new byte[]{1, 2}, store.peek(b).orElseThrow().payload());
            store.store(b, new byte[]{8, 9});
            assertArrayEquals(new byte[]{8, 9}, store.peek(a).orElseThrow().payload());
        }
        try (var store = open(4, false)) {
            assertArrayEquals(new byte[]{8, 9}, store.peek(a).orElseThrow().payload());
            assertArrayEquals(new byte[]{8, 9}, store.peek(b).orElseThrow().payload());
        }
    }

    @Test void scopedPlaneReadsReuseOnlyImmutableMetadataAndStillCheckEveryValueOwner() throws Exception {
        var config = new PagerConfig(0, 16, PagerConfig.Durability.BATCH, 4);
        var backing = new PlaneBacking(new RegionColdStore(directory.resolve("pager"), config));
        var routes = new AtomicInteger();
        try (var store = new SectionStore(new Pager(backing, config), new PagedValueStore(directory.resolve("coordinates")),
                (space, y) -> { routes.incrementAndGet(); return new byte[32]; })) {
            var a = key(2, -3, 4); var b = key(3, -3, 4);
            store.store(a, new byte[]{1}); var aValueKey = backing.lastValueKey;
            store.store(b, new byte[]{8}); byte[] bValue = backing.lastValue.clone();
            store.flush(); backing.planeReads = 0; backing.valueReads = 0; routes.set(0);
            store.withPlaneReads(() -> {
                assertArrayEquals(new byte[]{1}, store.peek(a).orElseThrow().payload());
                assertArrayEquals(new byte[]{1}, store.peek(a).orElseThrow().payload());
                store.store(a, new byte[]{7});
                assertArrayEquals(new byte[]{7}, store.peek(a).orElseThrow().payload(), "mutable values are never memoized");
                backing.cold.write(aValueKey, bValue, 4);
                assertThrows(IOException.class, () -> store.peek(a), "a reused plane must not bypass the complete value owner check");
            });
            assertEquals(1, backing.planeReads, "the warm0 pager fetches one immutable plane for the batch");
            assertEquals(5, backing.valueReads, "all reads and replacement still inspect their actual value record");
            assertEquals(1, routes.get(), "the same exact dimension/Y route is hashed only once in a batch");
            assertArrayEquals(new byte[]{8}, store.peek(b).orElseThrow().payload());
            assertEquals(2, backing.planeReads, "ordinary reads after the scope remain fresh");
            assertEquals(2, routes.get());
        }
    }

    @Test void canonicalWindowReadResolvesOneRouteForAllBodiesFromTheSameEpoch() throws Exception {
        var config = new PagerConfig(0, 16, PagerConfig.Durability.BATCH, 4);
        var backing = new PlaneBacking(new RegionColdStore(directory.resolve("pager"), config));
        try (var store = new SectionStore(new Pager(backing, config), new PagedValueStore(directory.resolve("coordinates")))) {
            var roofs = new CanonicalSkyRoofIndex(store, new PagedValueStore(directory.resolve("coordinates")));
            var updates = new java.util.ArrayList<CanonicalSkyRoofIndex.BodyUpdate>();
            for (int y = -48; y < 48; y++) updates.add(new CanonicalSkyRoofIndex.BodyUpdate(key(2, y, -3),
                    new byte[]{(byte)y}, new byte[]{1}, new byte[256]));
            var column = key(2, 0, -3).column();
            roofs.replaceColumn(SPACE, column.x(), column.z(), updates, null);
            roofs.flush();
            backing.routeReads = 0; backing.valueReads = 0;

            var actual = roofs.readBodies(SPACE, column.x(), column.z(), ExactInteger.of(-48), ExactInteger.of(48));
            assertEquals(96, actual.size());
            for (int y = -48; y < 48; y++) assertArrayEquals(new byte[]{(byte)y}, actual.get(ExactInteger.of(y)).payload());
            assertEquals(104, backing.valueReads, "one head, seven nodes and all 96 per-owner bodies are still read");
            assertEquals(3, backing.routeReads, "head, nodes and bodies each resolve their immutable storage plane once");
        }
    }

    @Test void scopedPlaneReadsObserveNewCollidingHeadsAndNeverMemoizeAbsence() throws Exception {
        try (var store = open(4, true)) {
            var a = key(2, 0, -3);
            var b = new LogicalSectionKey(new SpaceId("unbound:the_nether"), a.x(), a.y(), a.z());
            var c = key(2, 1, -3);
            store.store(a, new byte[]{1}); store.flush();
            store.withPlaneReads(() -> {
                assertArrayEquals(new byte[]{1}, store.peek(a).orElseThrow().payload());
                assertTrue(store.peek(b).isEmpty());
                store.store(b, new byte[]{2});
                assertArrayEquals(new byte[]{2}, store.peek(b).orElseThrow().payload());
                assertTrue(store.peek(c).isEmpty());
                store.store(c, new byte[]{3}); store.flush();
                assertArrayEquals(new byte[]{3}, store.peek(c).orElseThrow().payload());
                assertArrayEquals(new byte[]{2}, store.peek(b).orElseThrow().payload());
                assertArrayEquals(new byte[]{1}, store.peek(a).orElseThrow().payload());
            });
        }
        try (var store = open(4, true)) {
            assertArrayEquals(new byte[]{3}, store.peek(key(2, 1, -3)).orElseThrow().payload());
        }
    }

    @Test void nestedAndExceptionalScopesRestoreTheirCallerWithoutSharingWithOtherThreads() throws Exception {
        var config = new PagerConfig(0, 16, PagerConfig.Durability.BATCH, 4);
        var backing = new PlaneBacking(new RegionColdStore(directory.resolve("pager"), config));
        try (var store = new SectionStore(new Pager(backing, config), new PagedValueStore(directory.resolve("coordinates")))) {
            var key = key(2, -3, 4); store.store(key, new byte[]{1}); store.flush(); backing.planeReads = 0;
            store.withPlaneReads(() -> {
                store.peek(key); assertEquals(1, backing.planeReads);
                store.withPlaneReads(() -> { store.peek(key); assertEquals(2, backing.planeReads); });
                store.peek(key); assertEquals(2, backing.planeReads, "the outer scope's immutable plane is restored");
                var other = CompletableFuture.supplyAsync(() -> {
                    try { return store.peek(key).orElseThrow().payload(); }
                    catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
                });
                try { assertArrayEquals(new byte[]{1}, other.get(10, TimeUnit.SECONDS)); }
                catch (Exception failure) { throw new IOException("ordinary concurrent access must not wait for the batch scope", failure); }
                assertEquals(3, backing.planeReads, "a concurrent caller cannot borrow the batch's memo");
                assertThrows(IOException.class, () -> store.withPlaneReads(() -> {
                    store.peek(key); throw new IOException("injected scoped failure");
                }));
                assertEquals(4, backing.planeReads);
                store.peek(key); assertEquals(4, backing.planeReads, "exception cleanup restores the outer scope");
            });
            store.peek(key); assertEquals(5, backing.planeReads, "the outermost scope releases its memo");
        }
    }

    @Test void scopedImmutablePlaneReuseRetainsCollisionBucketCycleValidation() throws Exception {
        var config = new PagerConfig(0, 16, PagerConfig.Durability.BATCH, 4);
        var backing = new PlaneBacking(new RegionColdStore(directory.resolve("pager"), config));
        try (var store = new SectionStore(new Pager(backing, config), new PagedValueStore(directory.resolve("coordinates")), (space, y) -> new byte[32])) {
            store.store(key(2, 0, -3), new byte[]{1}); store.flush();
            assertEquals(0, backing.lastPlane[backing.lastPlane.length - 1], "the fixture initially has one plane with no successor");
            byte[] cyclic = Arrays.copyOf(backing.lastPlane, backing.lastPlane.length + 16);
            cyclic[backing.lastPlane.length - 1] = 1;
            ByteBuffer.wrap(cyclic, backing.lastPlane.length, 16).putLong(backing.head.getMostSignificantBits()).putLong(backing.head.getLeastSignificantBits());
            backing.cold.write(backing.lastPlaneKey, cyclic, 4);
            var failure = assertThrows(IOException.class, () -> store.withPlaneReads(() -> store.peek(key(2, 1, -3))));
            assertEquals("Section-plane collision bucket contains a cycle", failure.getMessage());
        }
    }

    /** A real write-through pager, counting only the metadata/value fetches relevant to reuse. */
    private static final class PlaneBacking implements ColdBacking {
        private final ColdBacking cold;
        private int planeReads, routeReads, valueReads;
        private LogicalChunkKey lastPlaneKey, lastValueKey;
        private byte[] lastPlane, lastValue;
        private UUID head;
        PlaneBacking(ColdBacking cold) { this.cold = cold; }
        @Override public Optional<StoredChunk> read(LogicalChunkKey key) throws IOException {
            if (key.space().value().equals("unbound:section_planes")) planeReads++;
            if (key.space().value().equals("unbound:section_routes")) routeReads++;
            if (key.space().value().startsWith("unbound:section_values/")) valueReads++;
            return cold.read(key);
        }
        @Override public boolean contains(LogicalChunkKey key) throws IOException { return cold.contains(key); }
        @Override public void write(LogicalChunkKey key, byte[] payload, int version) throws IOException {
            if (key.space().value().equals("unbound:section_planes")) { lastPlaneKey = key; lastPlane = payload.clone(); }
            if (key.space().value().startsWith("unbound:section_values/")) { lastValueKey = key; lastValue = payload.clone(); }
            if (key.space().value().equals("unbound:section_routes")) {
                var input = ByteBuffer.wrap(payload); input.getInt(); head = new UUID(input.getLong(), input.getLong());
            }
            cold.write(key, payload, version);
        }
        @Override public void delete(LogicalChunkKey key) throws IOException { cold.delete(key); }
        @Override public void sync() throws IOException { cold.sync(); }
        @Override public void close() throws IOException { cold.close(); }
    }

    private SectionStore open(int version, boolean collision) throws Exception {
        var config = new PagerConfig(1L << 20, 16, PagerConfig.Durability.BATCH, version);
        var pager = new Pager(new RegionColdStore(directory.resolve("pager"), config), config);
        var pages = new PagedValueStore(directory.resolve("coordinates"));
        return collision ? new SectionStore(pager, pages, (space, y) -> new byte[32]) : new SectionStore(pager, pages);
    }

    private static LogicalSectionKey key(long x, long y, long z) {
        return new LogicalSectionKey(SPACE, ExactInteger.of(x), ExactInteger.of(y), ExactInteger.of(z));
    }
}
