package dev.kyoki.unbound.pager;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalOrigin;
import java.nio.file.Files;
import java.nio.file.Path;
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
