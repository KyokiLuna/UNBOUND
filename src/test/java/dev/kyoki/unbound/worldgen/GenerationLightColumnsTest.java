package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import net.minecraft.world.chunk.light.BlockLightStorage;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.junit.jupiter.api.Test;

class GenerationLightColumnsTest {
    @Test void pendingCursorMatchesNativeTraversalAndFallbacks() {
        var lighting = nativeProvider();
        var storage = ((ChunkLightProvider<?, ?>)lighting.get(LightType.SKY)).lightStorage;
        var table = new Long2ObjectOpenHashMap<ChunkNibbleArray>();
        var pending = new PendingLightSections(table);
        var nativeQueue = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<ChunkNibbleArray>());
        var data = new ChunkNibbleArray(5);
        for (int i = -512; i < 512; i++) {
            long key = ChunkSectionPos.asLong(i, -i, i * 7);
            pending.queue().put(key, data);
            nativeQueue.put(key, data);
        }
        var ordinary = pending.cursor(storage, pending.queue());
        assertNotSame(ordinary.next(), ordinary.next());
        GenerationLightColumns.configureWriters(lighting, true);
        var actual = pending.cursor(storage, pending.queue());
        var expected = Long2ObjectMaps.fastIterator(nativeQueue);
        while (expected.hasNext()) {
            var row = expected.next();
            var got = actual.next();
            assertEquals(row.getLongKey(), got.getLongKey());
            assertSame(row.getValue(), got.getValue());
            if ((row.getLongKey() & 1) == 0) {
                expected.remove();
                actual.remove();
            }
        }
        assertFalse(actual.hasNext());
        assertEquals(nativeQueue, pending.queue());
        // A replacement queue must be traversed through its own entry set.
        nativeQueue.clear();
        assertFalse(pending.cursor(storage, nativeQueue).hasNext());
        var custom = new PendingLightSections(new Long2ObjectOpenHashMap<ChunkNibbleArray>() {});
        custom.queue().put(1L, data);
        custom.queue().put(2L, data);
        var cursor = custom.cursor(storage, custom.queue());
        assertNotSame(cursor.next(), cursor.next());
    }

    private static LightingProvider nativeProvider() {
        WorldgenSampling.registries();
        return new LightingProvider(new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { return null; }
            @Override public BlockView getWorld() { return EmptyBlockView.INSTANCE; }
        }, true, true);
    }

    private static LightingProvider queuedWriter() {
        var lighting = nativeProvider();
        GenerationLightColumns.configureWriters(lighting, true);
        return lighting;
    }

    @Test void parkedLightSectionsDoNotAllocateEntriesOnEverySweep() {
        var lighting = queuedWriter();
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var pending = new ChunkNibbleArray(11);
        var key = ChunkSectionPos.from(0, 0, 0);
        for (var type : LightType.values()) {
            for (int i = -4096; i < 4096; i++)
                lighting.enqueueSectionData(type, ChunkSectionPos.from(i >> 8, (i & 255) - 128, 0), pending);
            for (int i = 0; i < 12; i++) {
                lighting.enqueueSectionData(type, key, pending);
                lighting.doLightUpdates();
            }
            long start = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 16; i++) {
                lighting.enqueueSectionData(type, key, pending);
                lighting.doLightUpdates();
            }
            long bytes = bean.getCurrentThreadAllocatedBytes() - start;
            System.out.println("Parked " + type + " scan bytes " + bytes);
            assertTrue(bytes >= 0 && bytes < 65536, "allocations scanning queued " + type + " sections: " + bytes);
            assertSame(pending, lighting.get(type).getLightSection(key));
        }
    }

    @Test void pendingLightKeepsReplacementsCancellationsAndRetainedSections() {
        var lighting = queuedWriter();
        var active = ChunkSectionPos.from(0, 0, 0);
        var later = ChunkSectionPos.from(-17, -42, 31);
        var cancelled = ChunkSectionPos.from(23, 5, -19);
        var original = new ChunkNibbleArray(3);
        var replacement = new ChunkNibbleArray(13);
        for (var type : LightType.values()) {
            lighting.enqueueSectionData(type, active, original);
            lighting.enqueueSectionData(type, later, original);
            lighting.enqueueSectionData(type, cancelled, original);
        }
        lighting.doLightUpdates();
        lighting.setSectionStatus(active, false);
        lighting.doLightUpdates();
        for (var type : LightType.values()) {
            var engine = (ChunkLightProvider<?, ?>)lighting.get(type);
            assertSame(original, engine.lightStorage.uncachedStorage.get(active.asLong()));
            assertNull(engine.lightStorage.uncachedStorage.get(later.asLong()));
            assertSame(original, engine.getLightSection(later));
            lighting.enqueueSectionData(type, later, replacement);
            lighting.enqueueSectionData(type, cancelled, null);
        }
        lighting.setRetainData(active.toChunkPos(), true);
        lighting.setSectionStatus(active, true);
        lighting.setSectionStatus(later, false);
        lighting.doLightUpdates();
        for (var type : LightType.values()) {
            var engine = (ChunkLightProvider<?, ?>)lighting.get(type);
            assertNull(engine.lightStorage.uncachedStorage.get(active.asLong()));
            assertSame(original, engine.getLightSection(active));
            assertNull(engine.getLightSection(cancelled));
            assertSame(replacement, engine.lightStorage.uncachedStorage.get(later.asLong()));
        }
        lighting.setSectionStatus(active, false);
        lighting.setSectionStatus(later, true);
        lighting.doLightUpdates();
        for (var type : LightType.values()) {
            var engine = (ChunkLightProvider<?, ?>)lighting.get(type);
            assertSame(original, engine.lightStorage.uncachedStorage.get(active.asLong()));
            assertNull(engine.getLightSection(later));
        }
    }

    private static SkyLightStorage.Data sky() {
        return new SkyLightStorage.Data(new Long2ObjectOpenHashMap<>(), new Long2IntOpenHashMap(), -127);
    }

    private static final class CountingTable extends Long2ObjectOpenHashMap<ChunkNibbleArray> {
        int reads;
        @Override public ChunkNibbleArray get(long key) {
            reads++;
            return super.get(key);
        }
    }

    @Test void adjacentSectionFrontierDoesNotThrashTheWorkingLightTable() {
        var table = new CountingTable();
        var writer = new BlockLightStorage.Data(table);
        GenerationLightColumns.cacheWorkingSections(writer);
        long[] keys = new long[27];
        var values = new ChunkNibbleArray[keys.length];
        int i = 0;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = -1; y <= 1; y++) {
            keys[i] = ChunkSectionPos.asLong(x, y, z);
            values[i] = new ChunkNibbleArray(i & 15);
            writer.put(keys[i], values[i]);
            i++;
        }
        writer.clearCache();
        for (int step = 0; step < 256; step++)
            for (int n = 0; n < keys.length; n++) assertSame(values[n], writer.get(keys[n]));
        System.out.println("Working light table reads: " + table.reads);
        assertEquals(keys.length, table.reads);

        // Evict the native two entries without an explicit reset after each write.
        long a = keys[0], b = keys[1], c = keys[2];
        writer.put(a, new ChunkNibbleArray(7));
        assertEquals(7, writer.get(a).get(2, 2, 2));
        writer.get(b);
        writer.get(c);
        assertNotNull(writer.removeChunk(a));
        assertNull(writer.get(a));
        writer.put(a, values[0]);
        assertSame(values[0], writer.get(a));
        var copy = writer.replaceWithCopy(a);
        assertNotSame(values[0], copy);
        assertSame(copy, writer.get(a));
        writer.get(b);
        writer.get(c);
        writer.disableCache();
        int reads = table.reads;
        for (int n = 0; n < 10; n++) assertSame(copy, writer.get(a));
        assertEquals(reads + 10, table.reads);
    }

    @Test void workingSlotsCompareTheFullKeyAndHonorNativeReset() {
        var table = new CountingTable();
        var writer = new BlockLightStorage.Data(table);
        GenerationLightColumns.cacheWorkingSections(writer);
        long[] keys = {ChunkSectionPos.asLong(-256, -5, 7), ChunkSectionPos.asLong(0, -5, 7),
                ChunkSectionPos.asLong(256, -5, 7)};
        for (int i = 0; i < keys.length; i++) writer.put(keys[i], new ChunkNibbleArray(i + 1));
        for (int cycle = 0; cycle < 3; cycle++)
            for (int i = 0; i < keys.length; i++) assertEquals(i + 1, writer.get(keys[i]).get(0, 0, 0));
        int reads = table.reads;
        writer.clearCache();
        assertNotNull(writer.get(keys[2]));
        assertEquals(reads + 1, table.reads);
        writer.disableCache();
        GenerationLightColumns.cacheWorkingSections(writer);
        for (int i = 0; i < 4; i++) assertNotNull(writer.get(keys[2]));
        assertEquals(reads + 5, table.reads);
    }

    @Test void singleColumnPublicationDoesNotCloneTheWholeTallWindow() {
        var writer = sky();
        GenerationLightColumns.enable(writer);
        var management = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(management instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemoryEnabled()) return;
        var dark = new ChunkNibbleArray();
        for (int x = -6; x < 7; x++) for (int z = -6; z < 7; z++) for (int y = -127; y < 127; y++)
            writer.put(ChunkSectionPos.asLong(x, y, z), dark);
        long at = ChunkSectionPos.asLong(-4, 20, -3);
        var first = writer.copy();
        first.disableCache();
        long thread = Thread.currentThread().getId();
        long start = allocation.getThreadAllocatedBytes(thread);
        writer.replaceWithCopy(at).set(3, 4, 5, 9);
        var second = writer.copy();
        second.disableCache();
        long bytes = allocation.getThreadAllocatedBytes(thread) - start;
        assertSame(dark, first.get(at));
        assertEquals(9, second.get(at).get(3, 4, 5));
        assertTrue(bytes < 128 * 1024, "bytes for one changed section and publication: " + bytes);
    }

    @Test void snapshotsOwnIndependentWritesAndPreserveNativeCacheAndSkyBoundary() {
        var data = sky();
        GenerationLightColumns.enable(data);
        long key = ChunkSectionPos.asLong(-16, -127, 16);
        long column = ChunkSectionPos.withZeroY(key);
        data.columnToTopSection.put(column, 82);
        exercise(data);
        data.put(key, new ChunkNibbleArray(10));
        var before = data.copy();
        before.disableCache();
        data.columnToTopSection.put(column, 84);
        data.minSectionY = -128;
        assertEquals(-127, before.minSectionY);
        assertEquals(82, before.columnToTopSection.get(column));
    }

    @Test void blockSnapshotsAndOrdinaryNativeMapsRetainTheSameOperations() {
        var block = new BlockLightStorage.Data(new Long2ObjectOpenHashMap<>());
        GenerationLightColumns.enable(block);
        exercise(block);
        exercise(sky());
        var ordinary = new BlockLightStorage.Data(new Long2ObjectOpenHashMap<>());
        exercise(ordinary);
        GenerationLightColumns.enable(ordinary);
        assertNull(((GenerationLightColumns.Access)(Object)ordinary).unbound$columns(),
                "an existing native map must not switch storage under its readers");
    }

    @Test void publishedReadViewsRemainStableAcrossCollidingColumnsAndRepeatedUnload() throws Exception {
        var nativeMap = sky();
        var writer = sky();
        GenerationLightColumns.enable(writer);
        var random = new java.util.Random(81234);
        var keys = new long[1024];
        for (int i = 0; i < keys.length; i++)
            keys[i] = ChunkSectionPos.asLong((i & 31) - 16, i % 254 - 127, (i >> 5) - 16);
        var readers = java.util.concurrent.Executors.newFixedThreadPool(2);
        var tasks = new java.util.ArrayList<java.util.concurrent.Future<?>>();
        try {
            for (int batch = 0; batch < 64; batch++) {
                for (int i = 0; i < 512; i++) {
                    long key = keys[random.nextInt(keys.length)];
                    int value = random.nextInt(16);
                    if (value < 3) {
                        nativeMap.removeChunk(key);
                        writer.removeChunk(key);
                    } else if (value < 9 && nativeMap.containsKey(key)) {
                        nativeMap.replaceWithCopy(key).set(3, 5, 7, value);
                        writer.replaceWithCopy(key).set(3, 5, 7, value);
                    } else {
                        nativeMap.put(key, new ChunkNibbleArray(value));
                        writer.put(key, new ChunkNibbleArray(value));
                    }
                    nativeMap.clearCache();
                    writer.clearCache();
                }
                var reference = nativeMap.copy();
                var snapshot = writer.copy();
                reference.disableCache();
                snapshot.disableCache();
                tasks.add(readers.submit(() -> {
                    for (long key : keys) {
                        var expected = reference.get(key);
                        assertEquals(reference.containsKey(key), snapshot.containsKey(key));
                        if (expected == null) assertNull(snapshot.get(key));
                        else assertEquals(expected.get(3, 5, 7), snapshot.get(key).get(3, 5, 7));
                    }
                }));
            }
            for (var task : tasks) task.get();
        } finally {
            readers.shutdownNow();
        }
    }

    private static void exercise(ChunkToNibbleArrayMap<?> writer) {
        long a = ChunkSectionPos.asLong(-16, -127, 16);
        long b = ChunkSectionPos.asLong(0, 0, 0);
        long c = ChunkSectionPos.asLong(17, 126, -33);
        var shared = new ChunkNibbleArray(10);
        writer.put(a, shared);
        writer.put(b, shared);
        writer.put(c, shared);
        assertSame(shared, writer.get(a));
        var first = writer.copy();
        first.disableCache();
        var clone = writer.replaceWithCopy(a);
        clone.set(5, 1, 14, 11);
        assertSame(clone, writer.get(a));
        assertSame(shared, writer.removeChunk(b));
        writer.clearCache();
        var second = writer.copy();
        second.disableCache();
        first.put(c, new ChunkNibbleArray(8));
        var branch = first.copy();
        branch.disableCache();
        first.removeChunk(a);
        first.clearCache();
        writer.put(b, new ChunkNibbleArray(12));
        writer.clearCache();
        assertNull(first.get(a));
        assertSame(shared, branch.get(a));
        assertSame(shared, first.get(b));
        assertSame(shared, writer.get(c));
        assertSame(shared, second.get(c));
        assertFalse(second.containsKey(b));
        assertNull(second.get(b));
        assertTrue(branch.containsKey(b));
        assertEquals(8, branch.get(c).get(0, 0, 0));
        assertEquals(11, second.get(a).get(5, 1, 14));
        assertEquals(12, writer.get(b).get(0, 0, 0));
    }
}
