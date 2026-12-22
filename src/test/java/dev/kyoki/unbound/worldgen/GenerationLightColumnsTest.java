package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import net.minecraft.world.chunk.light.BlockLightStorage;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.junit.jupiter.api.Test;

class GenerationLightColumnsTest {
    private static SkyLightStorage.Data sky() {
        return new SkyLightStorage.Data(new Long2ObjectOpenHashMap<>(), new Long2IntOpenHashMap(), -127);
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
