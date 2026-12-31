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

    private static OreWrites fillSection() {
        var host = Blocks.STONE.getDefaultState();
        var ore = Blocks.IRON_ORE.getDefaultState();
        var writes = new OreWrites((x,y,z) -> host);
        for (int i = 0; i < 4096; i++) writes.set(i & 15, i >> 8, i >> 4 & 15, ore);
        return writes;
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
