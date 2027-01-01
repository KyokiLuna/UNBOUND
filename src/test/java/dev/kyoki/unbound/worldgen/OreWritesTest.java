package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OreWritesTest {
    @BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    @Test void denseOwnerDoesNotAllocateAnotherCopyOfTheKeysAtEachGrowth() {
        if (!(java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean)
                || !bean.isThreadAllocatedMemoryEnabled()) return;
        long thread = Thread.currentThread().getId();
        for (int i = 0; i < 16; i++) fillSection();
        // Allow for compressed or full JVM references. Doubling up to 4,096 entries
        // takes fewer than 16,384 reference slots for original and replacement states.
        long before = bean.getThreadAllocatedBytes(thread);
        var references = new BlockState[16384];
        long referenceBytes = bean.getThreadAllocatedBytes(thread) - before;
        java.lang.ref.Reference.reachabilityFence(references);
        long start = bean.getThreadAllocatedBytes(thread);
        int total = 0;
        for (int i = 0; i < 32; i++) total += fillSection().size();
        long bytes = (bean.getThreadAllocatedBytes(thread) - start) / 32;
        assertEquals(32 * 4096, total);
        // 32 KiB ordered keys, 32 KiB lookup slots and 8 KiB for headers and bookkeeping.
        assertTrue(bytes < referenceBytes + 72 * 1024, "bytes allocated per owner: " + bytes);
    }

    @Test void denseGrowthDoesNotKeepCopyingEarlierStates() {
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long id = Thread.currentThread().getId();
        var host = Blocks.STONE.getDefaultState();
        var ore = Blocks.IRON_ORE.getDefaultState();
        for (int n : new int[]{4096, 8193, 14209}) {
            for (int i = 0; i < 8; i++) dense(host, ore, n);
            long before = bean.getThreadAllocatedBytes(id);
            var refs = new BlockState[2 * n];
            long referenceBytes = bean.getThreadAllocatedBytes(id) - before;
            java.lang.ref.Reference.reachabilityFence(refs);
            long start = bean.getThreadAllocatedBytes(id);
            int total = 0;
            for (int i = 0; i < 16; i++) total += dense(host, ore, n).size();
            long bytes = (bean.getThreadAllocatedBytes(id) - start) / 16;
            assertEquals(16 * n, total);
            System.out.println("Private overlay writes=" + n + " bytes=" + bytes);
            // Two state references and one key per position, geometric growth of
            // the lookup index, and space for the final partial page and headers.
            long budget = referenceBytes + 4L * n + 8L * Integer.highestOneBit(n - 1) * 2 + 16384;
            assertTrue(bytes < budget, n + " writes allocated " + bytes + " bytes, budget " + budget);
        }
    }

    private static OreWrites dense(BlockState host, BlockState ore, int count) {
        var writes = new OreWrites((x,y,z) -> host);
        for (int i = 0; i < count; i++) writes.set(i & 15, (i >>> 8) - 63, i >>> 4 & 15, ore);
        return writes;
    }

    private static OreWrites fillSection() {
        var host = Blocks.STONE.getDefaultState();
        var ore = Blocks.IRON_ORE.getDefaultState();
        var writes = new OreWrites((x,y,z) -> host);
        for (int i = 0; i < 4096; i++) writes.set(i & 15, i >> 8, i >> 4 & 15, ore);
        return writes;
    }

    @Test void retirementAndTickFlagsSurvivePageEdgesRehashAndWideSlots() {
        var air = Blocks.AIR.getDefaultState();
        var stem = Blocks.CRIMSON_STEM.getDefaultState();
        var lava = Blocks.LAVA.getDefaultState();
        var body = Blocks.WEEPING_VINES_PLANT.getDefaultState();
        var tip = Blocks.WEEPING_VINES.getDefaultState();
        for (int edge : new int[]{16, 512, 1024, 1536, 32768, 65536}) {
            var writes = new OreWrites((x, y, z) -> air);
            for (int i = 0; i < edge - 3; i++) writes.set(-1, i, -1, stem);
            writes.setDelta(1, 4, 2, lava);
            writes.set(1, 5, 2, lava);
            writes.scheduleSpring(1, 5, 2);
            writes.setVine(2, 6, 2, body);
            writes.setVine(2, 5, 2, body);
            writes.setVine(2, 4, 2, tip);
            writes.setVine(3, 4, 2, tip);
            int column = OreContribution.column(0, 0);
            var first = writes.freeze(0);
            int start = first.start(column);
            assertEquals(start + 6, first.end(column));
            assertTrue(first.delta(start));
            assertTrue(first.spring(start + 1));
            for (int i = start + 2; i < start + 6; i++) assertTrue(first.vine(i));
            assertSame(body, writes.set(2, 5, 2, stem));
            assertSame(lava, writes.set(1, 4, 2, air));
            assertSame(lava, writes.set(1, 5, 2, air));
            var last = writes.freeze(0);
            int at = last.start(column);
            assertEquals(at + 2, last.end(column));
            assertSame(stem, last.state(at));
            assertFalse(last.delta(at) || last.spring(at) || last.vine(at));
            assertSame(tip, last.state(at + 1));
            assertTrue(last.vine(at + 1));
            assertTrue(first.delta(start) && first.spring(start + 1) && first.vine(start + 3));
            assertSame(body, first.state(start + 3));
        }
    }

    @Test void pendingReadCannotShadowAWriteAcrossGrowthOrAliasZero() {
        var host = Blocks.STONE.getDefaultState();
        var ore = Blocks.IRON_ORE.getDefaultState();
        var other = Blocks.GOLD_ORE.getDefaultState();
        var writes = new OreWrites((x,y,z) -> host);
        assertSame(host, writes.read(-16, 0, -16)); // packed key zero
        for (int y = 1; y <= 65536; y++) writes.set(-16, y, -16, ore);
        assertSame(host, writes.set(-16, 0, -16, other));
        assertSame(other, writes.set(-16, 0, -16, ore));
        assertSame(ore, writes.read(-16, 0, -16));
        assertSame(host, writes.read(-16, 1 << 20, -16));
        assertSame(host, writes.read(-16, -(1 << 19), -16));
        assertSame(host, writes.set(-16, -(1 << 19), -16, other));
        for (int y = 65536; y >= 0; y--) assertSame(ore, writes.read(-16, y, -16));
        assertSame(other, writes.read(-16, -(1 << 19), -16));
        assertEquals(65538, writes.size());
    }

    @Test void nativeReadThenSetAndFreezeUseOneGeometrySamplePerPosition() {
        int[] samples = {0};
        var host = Blocks.NETHERRACK.getDefaultState();
        var ore = Blocks.NETHER_QUARTZ_ORE.getDefaultState();
        var writes = new OreWrites((x,y,z) -> { samples[0]++; return host; });
        for (int i = 0; i < 4096; i++) {
            int x = (i & 15) - 8, y = (i >> 8) - 8, z = (i >> 4 & 15) - 8;
            assertSame(host, writes.read(x, y, z));
            assertSame(host, writes.set(x, y, z, ore));
            assertSame(ore, writes.read(x, y, z));
        }
        var frozen = writes.freeze(0);
        assertEquals(4096, samples[0], "section set and freeze should reuse the host observed by the native vein");
        assertSame(ore, writes.set(0, 0, 0, host));
        assertSame(host, writes.read(0, 0, 0));
        assertSame(ore, frozen.state(frozen.start(4)), "frozen result cannot alias the next write");
    }

    @Test void rewritesAndHaloReadsMatchOrderedNativeOverlay() {
        var rng = new java.util.Random(7291);
        OreContribution.Host base = (x,y,z) -> ((x ^ y ^ z) & 1) == 0
                ? Blocks.STONE.getDefaultState() : Blocks.DEEPSLATE.getDefaultState();
        var writes = new OreWrites(base);
        var reference = new Long2ObjectLinkedOpenHashMap<BlockState>();
        for (int i = 0; i < 24000; i++) {
            int x = rng.nextInt(48) - 16, y = rng.nextInt(4096) - 2048, z = rng.nextInt(48) - 16;
            var key = BlockPos.asLong(x, y, z);
            var old = reference.getOrDefault(key, base.at(x,y,z));
            if ((i & 1) == 0) assertSame(old, writes.read(x,y,z));
            // Simulate air-exposure reads, including outside the writable neighborhood.
            for (int dx : new int[]{-1,1}) assertSame(reference.getOrDefault(BlockPos.asLong(x+dx,y,z), base.at(x+dx,y,z)),
                    writes.read(x+dx,y,z));
            var next = Blocks.DIAMOND_ORE.getDefaultState();
            assertSame(old, writes.set(x,y,z,next));
            reference.put(key, next);
            if (i % 3 == 0) {
                var last = i % 2 == 0 ? base.at(x,y,z) : Blocks.GOLD_ORE.getDefaultState();
                assertSame(next, writes.set(x,y,z,last));
                reference.put(key, last);
            }
        }
        var frozen = writes.freeze(-2032);
        int[] cursor = new int[9];
        for (int c = 0; c < 9; c++) cursor[c] = frozen.start(c);
        for (var entry : reference.long2ObjectEntrySet()) {
            var p = BlockPos.fromLong(entry.getLongKey());
            int x = p.getX(), y = p.getY(), z = p.getZ();
            if (base.at(x,y,z) == entry.getValue()) continue;
            int i = cursor[OreContribution.column(x >> 4,z >> 4)]++;
            assertEquals(x & 15, frozen.x(i)); assertEquals(y + 2032, frozen.y(i)); assertEquals(z & 15, frozen.z(i));
            assertSame(base.at(x,y,z), frozen.host(i));
            assertSame(entry.getValue(), frozen.state(i));
        }
        for (int c = 0; c < 9; c++) assertEquals(frozen.end(c), cursor[c]);
    }
}
