package dev.kyoki.unbound.pager;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalSkyRoofIndexTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void signedSectionsSplitPagesAndDeletingHighestRoofRevealsNextIndependentColumn() throws Exception {
        var expected = new HashMap<Integer, byte[]>();
        try (var store = open()) {
            var roofs = index(store);
            // Force multiple leaf/internal splits in an insertion order unrelated to Y.
            for (int ordinal = 0; ordinal < 300; ordinal++) {
                int y = (ordinal * 137) % 300 - 150;
                byte[] summary = new byte[256];
                for (int cell = 0; cell < 256; cell++) if ((cell + y) % 7 == 0) summary[cell] = (byte)(Math.floorMod(y + cell, 16) + 1);
                expected.put(y, summary); roofs.replace(key(ExactInteger.of(y)), summary);
            }
            assertColumns(expected, roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            // Removing many highest entries crosses page boundaries and collapses roots.
            for (int y = 149; y >= -149; y--) {
                roofs.replace(key(ExactInteger.of(y)), new byte[256]); expected.remove(y);
                if (y % 37 == 0) assertColumns(expected, roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            }
            assertColumns(expected, roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertColumns(expected, roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            roofs.replace(key(ExactInteger.of(-150)), new byte[256]); roofs.flush();
            assertTrue(roofs.highest(SPACE, ExactInteger.of(2), ExactInteger.of(-3), 0, 0).isEmpty());
        }
        try (var store = open()) { assertTrue(Arrays.stream(index(store).highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3))).allMatch(java.util.Objects::isNull)); }
    }

    @Test void symbolicRoofKeysReopenAndDeletingTopNeverScansTheInterveningYRange() throws Exception {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var lower = new LogicalSectionKey(SPACE, huge, huge.negate(), huge.add(ExactInteger.ONE));
        var upper = new LogicalSectionKey(SPACE, lower.x(), huge, lower.z());
        byte[] low = new byte[256]; low[37] = 16;
        byte[] high = new byte[256]; high[37] = 2; high[38] = 4;
        try (var store = open()) {
            var roofs = index(store); roofs.replaceBody(lower, new byte[]{9}, new byte[]{3}, low); roofs.replace(upper, high);
            roofs.replaceColumnMetadata(SPACE, lower.x(), lower.z(), new byte[]{4}, new byte[]{5}); roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertEquals(huge.shiftLeft(4).add(ExactInteger.of(2)), roofs.highest(SPACE, lower.x(), lower.z(), 5, 2).orElseThrow());
            assertTrue(roofs.highest(new SpaceId("unbound:the_nether"), lower.x(), lower.z(), 5, 2).isEmpty());
            roofs.replace(upper, new byte[256]); roofs.flush();
        }
        try (var store = open()) {
            var actual = index(store).highestAll(SPACE, lower.x(), lower.z());
            assertEquals(huge.negate().shiftLeft(4).add(ExactInteger.of(16)), actual[37]);
            assertNull(actual[38]);
            assertArrayEquals(new byte[]{9}, index(store).readBody(lower).orElseThrow().payload());
            assertArrayEquals(new byte[]{5}, index(store).readColumnMetadata(SPACE, lower.x(), lower.z()).orElseThrow().structures());
        }
    }

    @Test void replacementOwnsInputAndRejectsOutOfSectionOffsets() throws Exception {
        try (var store = open()) {
            var roofs = index(store); byte[] summary = new byte[256]; summary[0] = 7;
            roofs.replace(key(ExactInteger.ZERO), summary); summary[0] = 15;
            assertEquals(ExactInteger.of(7), roofs.highest(SPACE, ExactInteger.of(2), ExactInteger.of(-3), 0, 0).orElseThrow());
            summary[1] = 17; assertThrows(IllegalArgumentException.class, () -> roofs.replace(key(ExactInteger.ONE), summary));
            assertThrows(IllegalArgumentException.class, () -> roofs.highest(SPACE, ExactInteger.of(2), ExactInteger.of(-3), 16, 0));
            roofs.flush();
        }
    }

    @Test void summaryReadsCloneOwnedOffsetsAndKeepMissingDifferentFromKnownEmpty() throws Exception {
        var section = key(ExactInteger.of(5));
        try (var store = open()) {
            var roofs = index(store);
            assertTrue(roofs.readSummary(section).isEmpty());
            byte[] summary = new byte[256]; summary[17] = 8;
            roofs.replaceBody(section, new byte[]{1}, new byte[]{2}, summary);
            byte[] read = roofs.readSummary(section).orElseThrow(); read[17] = 16;
            assertEquals(8, roofs.readSummary(section).orElseThrow()[17], "a halo consumer cannot mutate the owned native summary");
            roofs.replace(section, new byte[256]);
            assertArrayEquals(new byte[256], roofs.readSummary(section).orElseThrow(), "known empty geometry retains an authoritative zero summary");
            assertTrue(roofs.readSummary(key(ExactInteger.of(6))).isEmpty()); roofs.flush();
        }
        try (var store = open()) { assertArrayEquals(new byte[256], index(store).readSummary(section).orElseThrow()); }
    }

    @Test void authoritativeBodiesAndColumnMetadataReopenWithIndependentStableLightRevisions() throws Exception {
        var section = key(ExactInteger.of(-7)); byte[] zero = new byte[256];
        CanonicalSkyRoofIndex.Revisions saved;
        try (var store = open()) {
            var roofs = index(store);
            roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{1, 2}, new byte[]{7, 8}, zero)),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{3}, new byte[]{4}));
            var first = roofs.revisions(SPACE, section.x(), section.z());
            assertTrue(roofs.highest(SPACE, section.x(), section.z(), 0, 0).isEmpty(), "all-AIR body remains owned without creating a roof");
            assertArrayEquals(new byte[]{1, 2}, roofs.readBody(section).orElseThrow().payload());
            roofs.replaceBody(section, new byte[]{1, 9}, new byte[]{7, 8}, zero); // Tick/light metadata changed, geometry did not.
            var resaved = roofs.revisions(SPACE, section.x(), section.z());
            assertNotEquals(first.body(), resaved.body()); assertEquals(first.sky(), resaved.sky()); assertEquals(first.geometry(), resaved.geometry());
            roofs.replaceBody(section, new byte[]{1, 9}, new byte[]{7, 8}, zero);
            assertEquals(resaved, roofs.revisions(SPACE, section.x(), section.z()), "identical save is a complete no-op");
            roofs.replaceBody(section, new byte[]{2, 9}, new byte[]{7, 6}, zero); // Interior edit below the same source cutoff.
            var edited = roofs.revisions(SPACE, section.x(), section.z());
            assertNotEquals(resaved.geometry(), edited.geometry()); assertEquals(resaved.sky(), edited.sky());
            byte[] roof = new byte[256]; roof[17] = 5;
            roofs.replaceBody(section, new byte[]{2, 9}, new byte[]{7, 6}, roof);
            saved = roofs.revisions(SPACE, section.x(), section.z());
            assertNotEquals(edited.sky(), saved.sky()); assertEquals(edited.geometry(), saved.geometry());
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertEquals(saved, roofs.revisions(SPACE, section.x(), section.z()));
            var body = roofs.readBody(section).orElseThrow(); assertEquals(4, body.worldgenVersion()); assertArrayEquals(new byte[]{2, 9}, body.payload());
            var metadata = roofs.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow();
            assertArrayEquals(new byte[]{3}, metadata.header()); assertArrayEquals(new byte[]{4}, metadata.structures());
            assertEquals(ExactInteger.of(-7 * 16 + 5), roofs.highest(SPACE, section.x(), section.z(), 1, 1).orElseThrow());
            roofs.replace(section, new byte[256]);
            assertArrayEquals(new byte[]{2, 9}, roofs.readBody(section).orElseThrow().payload(), "removing a roof never deletes its authoritative AIR body");
            roofs.flush();
        }
    }

    @Test void durableNodesWithoutPublishedRootLeaveOldBodiesAndCatalogTogether() throws Exception {
        var section = key(ExactInteger.of(3)); byte[] summary = new byte[256]; summary[0] = 1;
        try (var store = open()) {
            var roofs = index(store);
            roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{1}, new byte[]{2}, summary)),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{3}, new byte[]{4}));
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store); byte[] changed = summary.clone(); changed[0] = 9;
            roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{11}, new byte[]{12}, changed)),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{13}, new byte[]{14}));
            store.flush(); // All new records are durable, but a crash before index.flush leaves the old root selected.
        }
        try (var store = open()) {
            var roofs = index(store);
            assertArrayEquals(new byte[]{1}, roofs.readBody(section).orElseThrow().payload());
            var metadata = roofs.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow();
            assertArrayEquals(new byte[]{3}, metadata.header()); assertArrayEquals(new byte[]{4}, metadata.structures());
            assertEquals(ExactInteger.of(49), roofs.highest(SPACE, section.x(), section.z(), 0, 0).orElseThrow());
            roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{21}, new byte[]{22}, summary)),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{23}, new byte[]{24})); roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertArrayEquals(new byte[]{21}, roofs.readBody(section).orElseThrow().payload());
            assertArrayEquals(new byte[]{24}, roofs.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow().structures());
        }
    }

    @Test void withheldStagedBodyCannotPublishTheNewColumnHead() throws Exception {
        var config = new PagerConfig(0, 32, PagerConfig.Durability.SYNC, 4, CoordinateIdentity.COMPACT_NUMERIC);
        var path = directory.resolve("pager");
        var section = key(ExactInteger.of(-3));
        var coordinates = new PagedValueStore(directory.resolve("coordinates"));
        var cold = new RegionColdStore(path, config);
        class Recording implements ColdBacking {
            Path first;
            @Override public Optional<StoredChunk> read(LogicalChunkKey key) throws IOException { return cold.read(key); }
            @Override public boolean contains(LogicalChunkKey key) throws IOException { return cold.contains(key); }
            @Override public void write(LogicalChunkKey key, byte[] payload, int version) throws IOException {
                cold.write(key, payload, version);
            }
            @Override public void writeUnpublished(LogicalChunkKey key, byte[] payload, int version) throws IOException {
                cold.writeUnpublished(key, payload, version);
                if (first == null) first = cold.regionPath(key);
            }
            @Override public void delete(LogicalChunkKey key) throws IOException { cold.delete(key); }
            @Override public void sync() throws IOException { cold.sync(); }
            @Override public void close() throws IOException { cold.close(); }
        }
        var backing = new Recording();
        try (var store = new SectionStore(new Pager(backing, config), coordinates, config.coordinateIdentity())) {
            var roofs = index(store);
            roofs.replaceBody(section, new byte[]{1}, new byte[]{2}, new byte[256]);
            roofs.flush();
            backing.first = null;
            roofs.replaceBody(section, new byte[]{11}, new byte[]{12}, new byte[256]);
            assertNotNull(backing.first);
            var held = directory.resolve("withheld");
            Files.move(backing.first, held);
            try {
                assertThrows(UncheckedIOException.class, roofs::flush);
            } finally {
                Files.move(held, backing.first);
            }
            assertArrayEquals(new byte[]{1}, index(store).readBody(section).orElseThrow().payload());
            roofs.flush();
        }
        try (var store = new SectionStore(new Pager(new RegionColdStore(path, config), config),
                coordinates, config.coordinateIdentity())) {
            assertArrayEquals(new byte[]{11}, index(store).readBody(section).orElseThrow().payload());
        }
    }

    @Test void unpublishedRecordsMustSyncBeforeTheColumnHeadCanChange() throws Exception {
        var config = new PagerConfig(1L << 20, 16, PagerConfig.Durability.SYNC, 4);
        var cold = new RegionColdStore(directory.resolve("pager"), config);
        var events = new ArrayList<String>();
        class RecordedBacking implements ColdBacking {
            boolean failSync;
            @Override public Optional<StoredChunk> read(LogicalChunkKey key) throws IOException { return cold.read(key); }
            @Override public boolean contains(LogicalChunkKey key) throws IOException { return cold.contains(key); }
            @Override public void write(LogicalChunkKey key, byte[] payload, int version) throws IOException {
                events.add("publish"); cold.write(key, payload, version);
            }
            @Override public void writeUnpublished(LogicalChunkKey key, byte[] payload, int version) throws IOException {
                events.add("stage"); cold.write(key, payload, version);
            }
            @Override public void delete(LogicalChunkKey key) throws IOException { cold.delete(key); }
            @Override public void sync() throws IOException {
                events.add("sync");
                if (failSync) throw new IOException("injected record sync failure");
                cold.sync();
            }
            @Override public void close() throws IOException { cold.close(); }
        }
        var backing = new RecordedBacking();
        var section = key(ExactInteger.of(3));
        try (var store = new SectionStore(new Pager(backing, config), new PagedValueStore(directory.resolve("coordinates")))) {
            var roofs = index(store); var shape = new byte[256];
            roofs.replaceColumn(SPACE, section.x(), section.z(),
                    List.of(new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{1}, new byte[]{2}, shape)),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{3}, new byte[]{4}));
            roofs.flush();
            events.clear();
            roofs.replaceColumn(SPACE, section.x(), section.z(),
                    List.of(new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{11}, new byte[]{12}, shape)),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{13}, new byte[]{14}));
            assertEquals(List.of("stage", "stage", "stage"), events, "replacement body, metadata and tree node are unpublished");
            backing.failSync = true;
            assertThrows(UncheckedIOException.class, roofs::flush);
            assertEquals(List.of("stage", "stage", "stage", "sync"), events, "failed sync must prevent head publication");
            var committed = index(store);
            assertArrayEquals(new byte[]{1}, committed.readBody(section).orElseThrow().payload());
            assertArrayEquals(new byte[]{4}, committed.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow().structures());
            backing.failSync = false;
            roofs.flush();
            assertArrayEquals(new byte[]{11}, committed.readBody(section).orElseThrow().payload());
            assertArrayEquals(new byte[]{14}, committed.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow().structures());
        }
    }

    @Test void failedMultiSectionBatchRestoresItsCompletePriorRoot() throws Exception {
        var section = key(ExactInteger.ZERO); byte[] zero = new byte[256];
        try (var store = open()) {
            var roofs = index(store); roofs.replaceBody(section, new byte[]{1}, new byte[]{2}, zero); roofs.flush();
            byte[] invalid = new byte[256]; invalid[0] = 17;
            for (int pending = 0; pending < 2; pending++) {
                // Keep unrelated created and retired records pending while the target rolls back.
                var other = new LogicalSectionKey(SPACE, ExactInteger.of(10 + pending), ExactInteger.of(3), ExactInteger.of(-13));
                roofs.replaceBody(other, new byte[]{21}, new byte[]{22}, zero);
                roofs.replaceColumn(SPACE, other.x(), other.z(), List.of(
                        new CanonicalSkyRoofIndex.BodyUpdate(other, new byte[]{(byte)(31 + pending)}, new byte[]{32}, zero)),
                        new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{33}, new byte[]{34}));
                var otherRevision = roofs.revisions(SPACE, other.x(), other.z());
                if (pending != 0) roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(
                        new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{2}, new byte[]{3}, zero)),
                        new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{6}, new byte[]{7}));
                var before = roofs.revisions(SPACE, section.x(), section.z());
                assertThrows(IllegalArgumentException.class, () -> roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(
                        new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{9}, new byte[]{8}, zero),
                        new CanonicalSkyRoofIndex.BodyUpdate(key(ExactInteger.ONE), new byte[]{7}, new byte[]{6}, invalid)),
                        new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{3}, new byte[]{4})));
                assertEquals(before, roofs.revisions(SPACE, section.x(), section.z()), "restore both durable and already-pending roots");
                assertArrayEquals(new byte[]{(byte)(1 + pending)}, roofs.readBody(section).orElseThrow().payload());
                assertTrue(roofs.readBody(key(ExactInteger.ONE)).isEmpty());
                if (pending == 0) assertTrue(roofs.readColumnMetadata(SPACE, section.x(), section.z()).isEmpty());
                else assertArrayEquals(new byte[]{7}, roofs.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow().structures());
                assertEquals(otherRevision, roofs.revisions(SPACE, other.x(), other.z()));
                assertArrayEquals(new byte[]{(byte)(31 + pending)}, roofs.readBody(other).orElseThrow().payload());
            }
            roofs.replaceBody(key(ExactInteger.of(2)), new byte[]{5}, new byte[]{6}, zero); roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertArrayEquals(new byte[]{2}, roofs.readBody(section).orElseThrow().payload());
            assertTrue(roofs.readBody(key(ExactInteger.ONE)).isEmpty());
            assertArrayEquals(new byte[]{5}, roofs.readBody(key(ExactInteger.of(2))).orElseThrow().payload());
            assertArrayEquals(new byte[]{7}, roofs.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow().structures());
            for (int column = 0; column < 2; column++) {
                var other = new LogicalSectionKey(SPACE, ExactInteger.of(10 + column), ExactInteger.of(3), ExactInteger.of(-13));
                assertArrayEquals(new byte[]{(byte)(31 + column)}, roofs.readBody(other).orElseThrow().payload());
                assertArrayEquals(new byte[]{34}, roofs.readColumnMetadata(SPACE, other.x(), other.z()).orElseThrow().structures());
            }
        }
    }

    @Test void freshSortedColumnPreservesEveryOwnerAndMixedBaselineRevisionsAcrossReopen() throws Exception {
        var updates = new java.util.ArrayList<CanonicalSkyRoofIndex.BodyUpdate>();
        var summaries = new HashMap<Integer, byte[]>();
        var baselines = new java.util.HashSet<ExactInteger>();
        for (int y = -48; y < 48; y++) {
            byte[] summary = new byte[256];
            if (Math.floorMod(y, 5) != 0) summary[Math.floorMod(y * 7, 256)] = (byte)(Math.floorMod(y, 16) + 1);
            summaries.put(y, summary);
            updates.add(new CanonicalSkyRoofIndex.BodyUpdate(key(ExactInteger.of(y)), new byte[]{(byte)y, 17}, new byte[]{(byte)y, 23}, summary));
            if (Math.floorMod(y, 3) == 0) baselines.add(ExactInteger.of(y));
        }
        var rejected = new LogicalSectionKey(SPACE, ExactInteger.of(11), ExactInteger.of(-9), ExactInteger.of(-13));
        CanonicalSkyRoofIndex.Revisions complete, metadataOnly;
        try (var store = open()) {
            var roofs = index(store);
            roofs.replaceColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3), new byte[]{1}, new byte[]{2});
            metadataOnly = roofs.revisions(SPACE, ExactInteger.of(2), ExactInteger.of(-3));
            assertTrue(roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-48), ExactInteger.of(48)).isEmpty());
            roofs.replaceColumn(SPACE, ExactInteger.of(2), ExactInteger.of(-3), updates,
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{3}, new byte[]{4}), baselines);
            complete = roofs.revisions(SPACE, ExactInteger.of(2), ExactInteger.of(-3));
            assertNotEquals(metadataOnly.body(), complete.body());
            assertNotEquals(metadataOnly.geometry(), complete.geometry(), "unproven new sections change geometry authority");
            assertNotEquals(metadataOnly.sky(), complete.sky(), "unproven nonempty summaries change SKY authority");
            assertColumns(summaries, roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            var bodies = roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-48), ExactInteger.of(48));
            assertEquals(96, bodies.size(), "zero-summary AIR sections remain authoritative body owners");
            for (int y = -48; y < 48; y++) assertArrayEquals(new byte[]{(byte)y, 17}, bodies.get(ExactInteger.of(y)).payload());
            assertArrayEquals(new byte[]{4}, roofs.readColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3)).orElseThrow().structures());

            // A previous header/catalog can exist without a tree. A malformed later section
            // cannot publish its earlier body or replace that independent metadata root.
            roofs.replaceColumnMetadata(SPACE, rejected.x(), rejected.z(), new byte[]{5}, new byte[]{6});
            var beforeFailure = roofs.revisions(SPACE, rejected.x(), rejected.z());
            assertThrows(IllegalArgumentException.class, () -> roofs.replaceColumn(SPACE, rejected.x(), rejected.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(rejected, new byte[]{7}, new byte[]{8}, new byte[256]),
                    new CanonicalSkyRoofIndex.BodyUpdate(new LogicalSectionKey(SPACE, rejected.x(), ExactInteger.ONE, rejected.z()),
                            new byte[]{9}, new byte[]{10}, new byte[255])),
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{11}, new byte[]{12})));
            assertEquals(beforeFailure, roofs.revisions(SPACE, rejected.x(), rejected.z()));
            assertTrue(roofs.readBody(rejected).isEmpty());
            assertArrayEquals(new byte[]{6}, roofs.readColumnMetadata(SPACE, rejected.x(), rejected.z()).orElseThrow().structures());
            assertEquals(complete, roofs.revisions(SPACE, ExactInteger.of(2), ExactInteger.of(-3)), "failed work leaves unrelated pending columns intact");
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertEquals(complete, roofs.revisions(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            assertColumns(summaries, roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3)));
            var bodies = roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-48), ExactInteger.of(48));
            assertEquals(96, bodies.size());
            for (int y = -48; y < 48; y++) assertArrayEquals(new byte[]{(byte)y, 17}, bodies.get(ExactInteger.of(y)).payload());
            assertArrayEquals(new byte[]{3}, roofs.readColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3)).orElseThrow().header());
            assertArrayEquals(new byte[]{4}, roofs.readColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3)).orElseThrow().structures());
            assertTrue(roofs.readBody(rejected).isEmpty());
            assertArrayEquals(new byte[]{6}, roofs.readColumnMetadata(SPACE, rejected.x(), rejected.z()).orElseThrow().structures());
        }
    }

    @Test void batchPersistsOnlyFinalReachableNodesAndRollsBackAPartiallyPersistedTree() throws Exception {
        var config = new PagerConfig(1L << 20, 16, PagerConfig.Durability.BATCH, 4);
        var cold = new RegionColdStore(directory.resolve("pager"), config);
        var writes = new java.util.concurrent.atomic.AtomicInteger();
        var failAt = new java.util.concurrent.atomic.AtomicInteger(-1);
        var active = new java.util.concurrent.atomic.AtomicReference<CanonicalSkyRoofIndex>();
        var probeOwner = new java.util.concurrent.atomic.AtomicBoolean(true);
        var nodeRoutes = new java.util.concurrent.atomic.AtomicInteger();
        var coordinates = new PagedValueStore(directory.resolve("coordinates"));
        ColdBacking backing = new ColdBacking() {
            @Override public java.util.Optional<StoredChunk> read(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws java.io.IOException { return cold.read(key); }
            @Override public boolean contains(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws java.io.IOException { return cold.contains(key); }
            @Override public void write(dev.kyoki.unbound.spatial.LogicalChunkKey key, byte[] payload, int version) throws java.io.IOException {
                if (nodePayload(payload)) {
                    assertRealNodeReferences(payload, coordinates);
                    if (probeOwner.getAndSet(false)) {
                        var foreign = new LogicalSectionKey(SPACE, ExactInteger.of(99), ExactInteger.ZERO, ExactInteger.ZERO);
                        assertThrows(IllegalStateException.class, () -> active.get().replace(foreign, new byte[256]));
                        assertThrows(IllegalStateException.class, () -> active.get().replace(key(ExactInteger.ZERO), new byte[256]));
                        assertThrows(IllegalStateException.class, () -> active.get().replaceColumnMetadata(SPACE, foreign.x(), foreign.z(), new byte[]{1}, new byte[]{2}));
                        assertThrows(IllegalStateException.class, () -> active.get().replaceColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3), new byte[]{1}, new byte[]{2}));
                        assertThrows(IllegalStateException.class, () -> active.get().replaceBody(foreign, new byte[]{1}, new byte[]{2}, new byte[256]));
                        assertThrows(IllegalStateException.class, () -> active.get().flush());
                    }
                    if (writes.incrementAndGet() == failAt.get()) throw new java.io.IOException("injected node persistence failure");
                }
                cold.write(key, payload, version);
            }
            @Override public void delete(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws java.io.IOException { cold.delete(key); }
            @Override public void sync() throws java.io.IOException { cold.sync(); }
            @Override public void close() throws java.io.IOException { cold.close(); }
        };
        var zero = new byte[256];
        var updates = new java.util.ArrayList<CanonicalSkyRoofIndex.BodyUpdate>();
        for (int y = -48; y < 48; y++) updates.add(new CanonicalSkyRoofIndex.BodyUpdate(key(ExactInteger.of(y)), new byte[]{1}, new byte[]{2}, zero));
        // Preserve ordered duplicate updates, rather than silently turning this API into a set.
        updates.add(new CanonicalSkyRoofIndex.BodyUpdate(key(ExactInteger.ZERO), new byte[]{3}, new byte[]{4}, zero));
        var center = key(ExactInteger.ZERO);
        var other = new LogicalSectionKey(SPACE, ExactInteger.of(15), ExactInteger.ZERO, ExactInteger.of(-11));
        try (var store = new SectionStore(new Pager(backing, config), coordinates, (space, y) -> {
            if (space.value().startsWith("unbound:sky_roof_nodes/")) nodeRoutes.incrementAndGet();
            return SectionStore.digest(space, y, CoordinateIdentity.LEGACY);
        })) {
            var roofs = index(store); active.set(roofs);
            roofs.replaceColumn(SPACE, center.x(), center.z(), updates,
                    new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{5}, new byte[]{6}));
            assertTrue(writes.get() < updates.size() / 2, "the batch persists final tree pages, not a COW path for every section");
            assertEquals(1, nodeRoutes.get(),
                    "final reachable nodes retain their allocation probes and stores but share one exact immutable plane route in the batch");
            assertArrayEquals(new byte[]{3}, roofs.readBody(key(ExactInteger.ZERO)).orElseThrow().payload());
            roofs.flush(); var before = roofs.revisions(SPACE, center.x(), center.z());
            roofs.replaceBody(other, new byte[]{9}, new byte[]{10}, zero);
            failAt.set(writes.get() + 2);
            var replacements = updates.stream().map(update -> new CanonicalSkyRoofIndex.BodyUpdate(update.section(), new byte[]{7}, new byte[]{8}, zero)).toList();
            var failure = assertThrows(java.io.UncheckedIOException.class, () -> roofs.replaceColumn(SPACE, center.x(), center.z(),
                    replacements, new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{11}, new byte[]{12})));
            assertEquals("injected node persistence failure", failure.getCause().getMessage());
            assertEquals(failAt.get(), writes.get(), "at least one new reachable node was physically saved before the failure");
            assertEquals(before, roofs.revisions(SPACE, center.x(), center.z()));
            for (int y = -48; y < 48; y++) assertArrayEquals(new byte[]{(byte)(y == 0 ? 3 : 1)}, roofs.readBody(key(ExactInteger.of(y))).orElseThrow().payload());
            assertArrayEquals(new byte[]{6}, roofs.readColumnMetadata(SPACE, center.x(), center.z()).orElseThrow().structures());
            assertArrayEquals(new byte[]{9}, roofs.readBody(other).orElseThrow().payload());
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            for (int y = -48; y < 48; y++) assertArrayEquals(new byte[]{(byte)(y == 0 ? 3 : 1)}, roofs.readBody(key(ExactInteger.of(y))).orElseThrow().payload());
            assertArrayEquals(new byte[]{6}, roofs.readColumnMetadata(SPACE, center.x(), center.z()).orElseThrow().structures());
            assertArrayEquals(new byte[]{9}, roofs.readBody(other).orElseThrow().payload());
        }
    }

    private static boolean nodePayload(byte[] payload) throws java.io.IOException {
        try (var input = new java.io.DataInputStream(new java.io.ByteArrayInputStream(payload))) {
            if (payload.length < 8 || input.readInt() != 0x55535631) return false; // SectionStore's complete value envelope.
            int descriptor = input.readInt();
            if (descriptor < 0 || descriptor > input.available() - 4) return false;
            input.skipNBytes(descriptor);
            return input.readInt() == 0x55535235; // Existing native SKY tree page payload.
        }
    }

    /** Inspect actual storage writes: neither child nor body references may leak private arena IDs. */
    private static void assertRealNodeReferences(byte[] payload, PagedValueStore coordinates) throws java.io.IOException {
        try (var input = new java.io.DataInputStream(new java.io.ByteArrayInputStream(payload))) {
            assertEquals(0x55535631, input.readInt());
            input.skipNBytes(input.readInt());
            assertEquals(0x55535235, input.readInt());
            input.skipNBytes(input.readInt());
            boolean leaf = input.readBoolean(); int size = input.readUnsignedByte();
            input.skipNBytes(4 * Long.BYTES);
            for (int i = 0; i < size; i++) {
                input.skipNBytes(input.readInt());
                if (leaf) input.skipNBytes(256);
                boolean reference = !leaf || input.readBoolean();
                if (reference) {
                    assertEquals(leaf ? 1 : 0, input.readUnsignedByte());
                    input.readLong(); input.readLong();
                    var descriptor = input.readNBytes(input.readInt());
                    var identity = dev.kyoki.unbound.gameplay.GameplayAddressPersistence.decode(coordinates, descriptor);
                    assertTrue(identity.x().absoluteBlock().signum() >= 0, "private negative ordinals cannot enter durable node references");
                }
                if (!leaf) input.skipNBytes(4 * Long.BYTES);
            }
            assertEquals(-1, input.read());
        }
    }

    @Test void failedBatchKeepsItsOriginalFailureWhenRemovingNewRecordsAlsoFails() throws Exception {
        var config = new PagerConfig(1L << 20, 16, PagerConfig.Durability.BATCH, 4);
        var cold = new RegionColdStore(directory.resolve("pager"), config);
        var failCleanup = new java.util.concurrent.atomic.AtomicBoolean();
        var cleanupFailure = new java.io.IOException("injected abandoned-record cleanup failure");
        ColdBacking backing = new ColdBacking() {
            @Override public java.util.Optional<StoredChunk> read(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws java.io.IOException { return cold.read(key); }
            @Override public boolean contains(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws java.io.IOException { return cold.contains(key); }
            @Override public void write(dev.kyoki.unbound.spatial.LogicalChunkKey key, byte[] payload, int version) throws java.io.IOException { cold.write(key, payload, version); }
            @Override public void delete(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws java.io.IOException {
                if (failCleanup.getAndSet(false)) throw cleanupFailure;
                cold.delete(key);
            }
            @Override public void sync() throws java.io.IOException { cold.sync(); }
            @Override public void close() throws java.io.IOException { cold.close(); }
        };
        var section = key(ExactInteger.ZERO); var other = new LogicalSectionKey(SPACE, ExactInteger.of(9), ExactInteger.ZERO, ExactInteger.of(-7));
        try (var store = new SectionStore(new Pager(backing, config), new PagedValueStore(directory.resolve("coordinates")))) {
            var roofs = index(store); var zero = new byte[256];
            roofs.replaceBody(section, new byte[]{1}, new byte[]{2}, zero);
            roofs.replaceBody(other, new byte[]{3}, new byte[]{4}, zero);
            var before = roofs.revisions(SPACE, section.x(), section.z());
            var invalid = new byte[256]; invalid[0] = 17; failCleanup.set(true);
            var failure = assertThrows(IllegalArgumentException.class, () -> roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{5}, new byte[]{6}, zero),
                    new CanonicalSkyRoofIndex.BodyUpdate(key(ExactInteger.ONE), new byte[]{7}, new byte[]{8}, invalid)), null));
            assertArrayEquals(new Throwable[]{cleanupFailure}, failure.getSuppressed());
            assertEquals(before, roofs.revisions(SPACE, section.x(), section.z()));
            assertArrayEquals(new byte[]{1}, roofs.readBody(section).orElseThrow().payload());
            assertArrayEquals(new byte[]{3}, roofs.readBody(other).orElseThrow().payload()); roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertArrayEquals(new byte[]{1}, roofs.readBody(section).orElseThrow().payload());
            assertArrayEquals(new byte[]{3}, roofs.readBody(other).orElseThrow().payload());
            assertTrue(roofs.readBody(key(ExactInteger.ONE)).isEmpty());
        }
    }

    @Test void hundredsOfImmutableRecordsUseCompactRegionsAndReopenWithoutReusingOldEpochCells() throws Exception {
        try (var store = open()) {
            var roofs = index(store);
            for (int y = 0; y < 100; y++) {
                byte[] summary = new byte[256]; summary[y] = 3;
                roofs.replaceBody(key(ExactInteger.of(y)), new byte[]{(byte)y}, new byte[]{1}, summary);
            }
            roofs.replaceColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3), new byte[]{2}, new byte[]{3}); roofs.flush();
        }
        try (var paths = Files.walk(directory.resolve("pager"))) {
            long regions = paths.filter(path -> path.toString().endsWith(".ubr")).count();
            assertTrue(regions <= 16, "hundreds of typed COW records must share region cells; actual region files=" + regions);
        }
        try (var store = open()) {
            var roofs = index(store); byte[] summary = new byte[256]; summary[99] = 9;
            roofs.replaceBody(key(ExactInteger.of(99)), new byte[]{101}, new byte[]{4}, summary); roofs.flush();
            assertArrayEquals(new byte[]{0}, roofs.readBody(key(ExactInteger.ZERO)).orElseThrow().payload());
            assertArrayEquals(new byte[]{101}, roofs.readBody(key(ExactInteger.of(99))).orElseThrow().payload());
        }
        try (var store = open()) {
            var roofs = index(store);
            assertEquals(ExactInteger.of(99 * 16 + 9), roofs.highest(SPACE, ExactInteger.of(2), ExactInteger.of(-3), 3, 6).orElseThrow());
            assertArrayEquals(new byte[]{3}, roofs.readColumnMetadata(SPACE, ExactInteger.of(2), ExactInteger.of(-3)).orElseThrow().structures());
        }
    }

    @Test void immutableRecordOrdinalsUseExactContinuationLocatorsAndReopen() throws Exception {
        var ordinal = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var section = key(ExactInteger.of(-2)); byte[] summary = new byte[256]; summary[0] = 11;
        try (var store = open()) {
            var roofs = new CanonicalSkyRoofIndex(store, new PagedValueStore(directory.resolve("coordinates")), ordinal);
            roofs.replaceBody(section, new byte[]{8}, new byte[]{9}, summary);
            roofs.replaceColumnMetadata(SPACE, section.x(), section.z(), new byte[]{6}, new byte[]{7}); roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            assertArrayEquals(new byte[]{8}, roofs.readBody(section).orElseThrow().payload());
            assertEquals(ExactInteger.of(-21), roofs.highest(SPACE, section.x(), section.z(), 0, 0).orElseThrow());
            assertArrayEquals(new byte[]{7}, roofs.readColumnMetadata(SPACE, section.x(), section.z()).orElseThrow().structures());
            roofs.replaceBody(section, new byte[]{5}, new byte[]{9}, summary); roofs.flush();
        }
        try (var store = open()) { assertArrayEquals(new byte[]{5}, index(store).readBody(section).orElseThrow().payload()); }
    }

    @Test void boundedRoofQueriesUseSignedHalfOpenSectionOwnersAndPreserveGlobalLookup() throws Exception {
        try (var store = open()) {
            var roofs = index(store);
            for (int y = -40; y <= 40; y++) {
                byte[] summary = new byte[256]; summary[0] = 16;
                if ((y & 1) == 0) summary[1] = 3;
                roofs.replace(key(ExactInteger.of(y)), summary);
            }
            var bounded = roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-11), ExactInteger.of(-4));
            assertEquals(ExactInteger.of(-5 * 16 + 16), bounded[0], "upper boundary interface is owned by section-5");
            assertEquals(ExactInteger.of(-6 * 16 + 3), bounded[1]); assertNull(bounded[2]);
            assertEquals(ExactInteger.of(40 * 16 + 16), roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3))[0]);
            assertTrue(Arrays.stream(roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(41), ExactInteger.of(100))).allMatch(java.util.Objects::isNull));
            assertTrue(Arrays.stream(roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-100), ExactInteger.of(-40))).allMatch(java.util.Objects::isNull));
            assertTrue(Arrays.stream(roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(5), ExactInteger.of(5))).allMatch(java.util.Objects::isNull));
            assertThrows(IllegalArgumentException.class, () -> roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.ONE, ExactInteger.ZERO));
            roofs.flush();
        }
    }

    @Test void symbolicBoundedRoofQueriesSkipDistantOutOfRangeSubtreesAndExactGaps() throws Exception {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        try (var store = open()) {
            var roofs = index(store);
            for (int offset = -20; offset < 20; offset++) {
                byte[] summary = new byte[256]; summary[7] = 9;
                roofs.replace(key(huge.add(ExactInteger.of(offset))), summary);
                byte[] negative = new byte[256]; negative[7] = 2;
                roofs.replace(key(huge.negate().add(ExactInteger.of(offset))), negative);
            }
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            ExactInteger min = huge.add(ExactInteger.of(-7)), max = huge.add(ExactInteger.of(3));
            assertEquals(huge.add(ExactInteger.of(2)).shiftLeft(4).add(ExactInteger.of(9)),
                    roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), min, max)[7]);
            assertEquals(huge.negate().add(ExactInteger.of(-1)).shiftLeft(4).add(ExactInteger.of(2)),
                    roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), huge.negate().add(ExactInteger.of(-3)), huge.negate())[7]);
            assertTrue(Arrays.stream(roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-100), ExactInteger.of(100))).allMatch(java.util.Objects::isNull),
                    "enormous empty range between negative and positive owners is never enumerated");
            assertTrue(Arrays.stream(roofs.highestAll(SPACE, ExactInteger.of(2), ExactInteger.of(-3), huge.shiftLeft(1), huge.shiftLeft(2))).allMatch(java.util.Objects::isNull),
                    "entire root below the lower bound has no eligible section");
        }
    }

    @Test void bodyBatchUsesSignedHalfOpenOwnersAndIncludesKnownAirWithoutRoofOnlyEntries() throws Exception {
        try (var store = open()) {
            var roofs = index(store);
            for (int y = -32; y <= 32; y++) {
                byte[] summary = new byte[256];
                if (y % 5 == 0) {
                    summary[0] = 3;
                    roofs.replace(key(ExactInteger.of(y)), summary);
                } else roofs.replaceBody(key(ExactInteger.of(y)), new byte[]{(byte)y}, new byte[]{1}, summary);
            }
            var result = roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-11), ExactInteger.of(-4));
            assertEquals(List.of(ExactInteger.of(-11), ExactInteger.of(-9), ExactInteger.of(-8), ExactInteger.of(-7), ExactInteger.of(-6)),
                    new java.util.ArrayList<>(result.keySet()));
            for (int y : new int[]{-11, -9, -8, -7, -6}) {
                var body = result.get(ExactInteger.of(y));
                assertArrayEquals(new byte[]{(byte)y}, body.payload());
                assertEquals(4, body.worldgenVersion());
            }
            assertTrue(roofs.highest(SPACE, ExactInteger.of(2), ExactInteger.of(-3), 0, 0).isPresent(), "fixture has separate roof-only owners");
            assertThrows(UnsupportedOperationException.class, result::clear);
            assertTrue(roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(-100), ExactInteger.of(-32)).isEmpty());
            assertTrue(roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(33), ExactInteger.of(100)).isEmpty());
            assertTrue(roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.ONE, ExactInteger.ONE).isEmpty());
            assertThrows(IllegalArgumentException.class, () -> roofs.readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.ONE, ExactInteger.ZERO));
            roofs.flush();
        }
        try (var store = open()) {
            var result = index(store).readBodies(SPACE, ExactInteger.of(2), ExactInteger.of(-3), ExactInteger.of(30), ExactInteger.of(33));
            assertEquals(List.of(ExactInteger.of(31), ExactInteger.of(32)), new java.util.ArrayList<>(result.keySet()));
        }
    }

    @Test void symbolicBodyBatchesReopenAndNeverEnumerateTheGapOrCrossColumnAndDimensionOwners() throws Exception {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var x = huge.negate(); var z = huge.add(ExactInteger.ONE);
        var nether = new SpaceId("unbound:the_nether");
        try (var store = open()) {
            var roofs = index(store);
            for (int offset = -12; offset <= 12; offset++) {
                for (var base : List.of(huge.negate(), huge)) {
                    var section = new LogicalSectionKey(SPACE, x, base.add(ExactInteger.of(offset)), z);
                    roofs.replaceBody(section, new byte[]{(byte)offset}, new byte[]{1}, new byte[256]);
                }
            }
            byte[] roof = new byte[256]; roof[0] = 4;
            roofs.replace(new LogicalSectionKey(SPACE, x, ExactInteger.ZERO, z), roof);
            roofs.replaceBody(new LogicalSectionKey(SPACE, x.add(ExactInteger.ONE), huge, z), new byte[]{101}, new byte[]{2}, roof);
            roofs.replaceBody(new LogicalSectionKey(nether, x, huge, z), new byte[]{102}, new byte[]{3}, roof);
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            var min = huge.add(ExactInteger.of(-3)); var max = huge.add(ExactInteger.of(3));
            var result = roofs.readBodies(SPACE, x, z, min, max);
            assertEquals(6, result.size());
            for (int offset = -3; offset < 3; offset++) assertArrayEquals(new byte[]{(byte)offset}, result.get(huge.add(ExactInteger.of(offset))).payload());
            assertArrayEquals(new byte[]{102}, roofs.readBodies(nether, x, z, huge, huge.add(ExactInteger.ONE)).get(huge).payload());
            assertArrayEquals(new byte[]{101}, roofs.readBodies(SPACE, x.add(ExactInteger.ONE), z, huge, huge.add(ExactInteger.ONE)).get(huge).payload());
            assertTrue(roofs.readBodies(SPACE, x, z, ExactInteger.of(-100), ExactInteger.of(100)).isEmpty(), "roof-only owner does not become an AIR body");
            assertEquals(50, roofs.readBodies(SPACE, x, z, huge.negate().add(ExactInteger.of(-12)), huge.add(ExactInteger.of(13))).size(),
                    "a batch walks the two populated clusters, never the enormous intervening Y distance");
        }
    }

    @Test void firstNineProvenBaselinePublicationsKeepTheCompleteSemanticWitnessStable() throws Exception {
        var initial = new UUID(0, 0);
        var lowY = ExactInteger.of(-3); var highY = ExactInteger.of(8);
        try (var store = open()) {
            var roofs = index(store);
            for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                var cx = ExactInteger.of(x); var cz = ExactInteger.of(z);
                byte[] low = new byte[256]; low[0] = 2;
                byte[] high = new byte[256]; high[0] = 9;
                roofs.replaceColumn(SPACE, cx, cz, List.of(
                        new CanonicalSkyRoofIndex.BodyUpdate(new LogicalSectionKey(SPACE, cx, lowY, cz), new byte[]{1}, new byte[]{2}, low),
                        new CanonicalSkyRoofIndex.BodyUpdate(new LogicalSectionKey(SPACE, cx, highY, cz), new byte[]{3}, new byte[]{4}, high)),
                        new CanonicalSkyRoofIndex.ColumnMetadata(new byte[]{5}, new byte[]{6}), Set.of(lowY, highY));
                assertNotEquals(initial, roofs.revisions(SPACE, cx, cz).body(), "baseline data still receives a durable body revision");
                for (int witnessZ = -1; witnessZ <= 1; witnessZ++) for (int witnessX = -1; witnessX <= 1; witnessX++) {
                    var witness = roofs.revisions(SPACE, ExactInteger.of(witnessX), ExactInteger.of(witnessZ));
                    assertEquals(initial, witness.sky(), "publishing any of the nine baselines cannot invalidate the captured SKY witness");
                    assertEquals(initial, witness.geometry(), "publishing any baseline cannot invalidate captured geometry");
                }
            }
            roofs.flush();
        }
        try (var store = open()) {
            var roofs = index(store);
            for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                var cx = ExactInteger.of(x); var cz = ExactInteger.of(z);
                var revision = roofs.revisions(SPACE, cx, cz);
                assertNotEquals(initial, revision.body()); assertEquals(initial, revision.sky()); assertEquals(initial, revision.geometry());
                assertArrayEquals(new byte[]{3}, roofs.readBody(new LogicalSectionKey(SPACE, cx, highY, cz)).orElseThrow().payload());
                assertEquals(ExactInteger.of(8 * 16 + 9), roofs.highest(SPACE, cx, cz, 0, 0).orElseThrow());
            }
        }
    }

    @Test void baselineClaimsNeverHideUnprovenNewBodiesOwnedEditsOrChangedAuthoritativeRoofSummaries() throws Exception {
        var y = ExactInteger.pow2(ExactInteger.TEN.pow(100)).add(ExactInteger.of(7));
        var initial = new UUID(0, 0);
        byte[] oldSummary = new byte[256]; oldSummary[0] = 4;
        byte[] newSummary = new byte[256]; newSummary[0] = 9;
        try (var store = open()) {
            var roofs = index(store);
            var section = key(y);
            // A physical zero is not proof for this symbolic logical section Y.
            roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{1}, new byte[]{2}, oldSummary)), null, Set.of(ExactInteger.ZERO));
            var unproven = roofs.revisions(SPACE, section.x(), section.z());
            assertNotEquals(initial, unproven.sky()); assertNotEquals(initial, unproven.geometry());
            roofs.replaceColumn(SPACE, section.x(), section.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(section, new byte[]{3}, new byte[]{4}, newSummary)), null, Set.of(y));
            var edited = roofs.revisions(SPACE, section.x(), section.z());
            assertNotEquals(unproven.body(), edited.body()); assertNotEquals(unproven.sky(), edited.sky()); assertNotEquals(unproven.geometry(), edited.geometry());

            var baseline = new LogicalSectionKey(SPACE, ExactInteger.of(3), y, section.z());
            roofs.replaceColumn(SPACE, baseline.x(), baseline.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(baseline, new byte[]{5}, new byte[]{6}, oldSummary)), null, Set.of(y));
            var first = roofs.revisions(SPACE, baseline.x(), baseline.z());
            assertEquals(initial, first.sky()); assertEquals(initial, first.geometry());
            roofs.replaceColumn(SPACE, baseline.x(), baseline.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(baseline, new byte[]{7}, new byte[]{6}, oldSummary)), null);
            var metadataOnly = roofs.revisions(SPACE, baseline.x(), baseline.z());
            assertNotEquals(first.body(), metadataOnly.body()); assertEquals(first.sky(), metadataOnly.sky()); assertEquals(first.geometry(), metadataOnly.geometry());

            var roofOnly = new LogicalSectionKey(SPACE, ExactInteger.of(4), y, section.z());
            roofs.replace(roofOnly, oldSummary);
            var authoritativeRoof = roofs.revisions(SPACE, roofOnly.x(), roofOnly.z());
            roofs.replaceColumn(SPACE, roofOnly.x(), roofOnly.z(), List.of(
                    new CanonicalSkyRoofIndex.BodyUpdate(roofOnly, new byte[]{8}, new byte[]{9}, newSummary)), null, Set.of(y));
            var changedRoof = roofs.revisions(SPACE, roofOnly.x(), roofOnly.z());
            assertNotEquals(authoritativeRoof.sky(), changedRoof.sky(), "existing roof-only offsets remain authoritative even before a body exists");
            assertEquals(authoritativeRoof.geometry(), changedRoof.geometry());
            assertEquals(y.shiftLeft(4).add(ExactInteger.of(9)), roofs.highest(SPACE, roofOnly.x(), roofOnly.z(), 0, 0).orElseThrow());
            roofs.flush();
        }
    }

    private static void assertColumns(Map<Integer, byte[]> expected, ExactInteger[] actual) {
        for (int cell = 0; cell < 256; cell++) {
            ExactInteger highest = null;
            for (var entry : expected.entrySet()) if (entry.getValue()[cell] != 0) {
                var candidate = ExactInteger.of(entry.getKey()).shiftLeft(4).add(ExactInteger.of(entry.getValue()[cell]));
                highest = highest == null ? candidate : highest.max(candidate);
            }
            assertEquals(highest, actual[cell], "block column " + cell);
        }
    }
    private CanonicalSkyRoofIndex index(SectionStore store) { return new CanonicalSkyRoofIndex(store, new PagedValueStore(directory.resolve("coordinates"))); }
    private SectionStore open() throws Exception {
        var config = new PagerConfig(1L << 20, 16, PagerConfig.Durability.BATCH, 4);
        return new SectionStore(new Pager(new RegionColdStore(directory.resolve("pager"), config), config), new PagedValueStore(directory.resolve("coordinates")));
    }
    private static LogicalSectionKey key(ExactInteger y) { return new LogicalSectionKey(SPACE, ExactInteger.of(2), y, ExactInteger.of(-3)); }
}
