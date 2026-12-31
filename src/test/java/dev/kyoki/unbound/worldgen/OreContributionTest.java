package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class OreContributionTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    private static OreContribution freeze(Long2ObjectLinkedOpenHashMap<BlockState> writes, int sourceBottom,
                                          OreContribution.Host host) {
        var overlay = new OreWrites(host);
        for (var entry : writes.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            overlay.set(BlockPos.unpackLongX(key), BlockPos.unpackLongY(key), BlockPos.unpackLongZ(key), entry.getValue());
        }
        return overlay.freeze(sourceBottom);
    }

    @Test void stemThroughAnyPartOfAVineRetiresOnlyTheInterruptedStrandAtPublication() {
        var air = Blocks.AIR.getDefaultState();
        var stem = Blocks.CRIMSON_STEM.getDefaultState();
        var body = Blocks.WEEPING_VINES_PLANT.getDefaultState();
        var tip = Blocks.WEEPING_VINES.getDefaultState();
        for (int cut = 1; cut <= 17; cut++) {
            var writes = new OreWrites((x, y, z) -> air);
            // Adjacent runs have no gap in the insertion order.
            writes.setVine(15, 2, 0, tip);
            for (int y = 17; y > 0; --y) writes.setVine(16, y, 0, y == 1 ? tip : body);
            writes.setVine(17, 3, 0, body);
            writes.setVine(17, 2, 0, tip);
            writes.set(16, cut, 0, stem);
            for (int y = 17; y > 0; --y)
                assertSame(y == cut ? stem : y == 1 ? tip : body, writes.read(16, y, 0));
            var frozen = writes.freeze(0);
            int east = OreContribution.column(1, 0), i = frozen.start(east);
            assertEquals(3, frozen.end(east) - i, "cut at " + cut);
            assertFalse(frozen.vine(i));
            assertSame(stem, frozen.state(i));
            assertEquals(cut, frozen.y(i));
            assertTrue(frozen.vine(i + 1) && frozen.vine(i + 2));
            assertTrue(frozen.hasVines(OreContribution.column(0, 0)));
        }
    }

    @Test void orderedWritesPreserveNegativeCoordinatesHalosAndLastValue() {
        var writes = new Long2ObjectLinkedOpenHashMap<BlockState>();
        var host = Blocks.STONE.getDefaultState();
        var first = Blocks.GOLD_ORE.getDefaultState();
        var last = Blocks.DIAMOND_ORE.getDefaultState();
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            writes.put(BlockPos.asLong(dx * 16 + 15, -80, dz * 16), first);
            writes.put(BlockPos.asLong(dx * 16, 0, dz * 16), host);
            writes.put(BlockPos.asLong(dx * 16, 335, dz * 16 + 15), first);
            writes.put(BlockPos.asLong(dx * 16 + 15, -80, dz * 16), last);
        }
        var data = freeze(writes, -64, (x,y,z) -> host);
        writes.clear();
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int column = OreContribution.column(dx, dz);
            int i = data.start(column);
            assertEquals(i + 2, data.end(column));
            assertEquals(15, data.x(i)); assertEquals(0, data.z(i)); assertEquals(-16, data.y(i));
            assertSame(host, data.host(i)); assertSame(last, data.state(i));
            assertEquals(0, data.x(i+1)); assertEquals(15, data.z(i+1)); assertEquals(399, data.y(i+1));
            assertSame(host, data.host(i+1)); assertSame(first, data.state(i+1));
        }
    }

    @Test void deltaLavaDoesNotImpersonateASpringAndReplacementsClearProvenance() {
        var rock = Blocks.NETHERRACK.getDefaultState();
        var lava = Blocks.LAVA.getDefaultState();
        var rim = Blocks.MAGMA_BLOCK.getDefaultState();
        for (int size : new int[]{0, 257}) {
            var writes = new OreWrites((x,y,z) -> rock);
            int y = 1;
            for (var state : Registries.BLOCK.stream().flatMap(b -> b.getStateManager().getStates().stream())
                    .filter(s -> s != rock).limit(size).toList()) writes.set(-1, y++, 0, state);
            writes.setDelta(16, 0, 1, rim);
            writes.setDelta(16, 0, 1, lava);
            writes.setDelta(17, 0, 1, rim);
            writes.setDelta(18, 0, 1, lava);
            writes.set(18, 0, 1, Blocks.BASALT.getDefaultState());
            writes.set(19, 0, 1, lava);
            writes.scheduleSpring(19, 0, 1);
            var frozen = writes.freeze(0);
            int at = frozen.start(5);
            assertTrue(frozen.delta(at) && frozen.delta(at + 1));
            assertFalse(frozen.delta(at + 2) || frozen.delta(at + 3));
            assertFalse(frozen.spring(at));
            assertTrue(frozen.spring(at + 3));
            assertSame(lava, frozen.state(at));
            assertSame(rim, frozen.state(at + 1));
            writes.set(16, 0, 1, rock);
            assertTrue(frozen.delta(at));
            assertThrows(IllegalArgumentException.class, () -> writes.setDelta(0, 0, 0, rock));
        }
    }

    @Test void springUpdatesFollowOnlyTheAcceptedFinalWriteThroughColumnScatterAndOverflow() {
        var rock = Blocks.NETHERRACK.getDefaultState();
        var lava = Blocks.LAVA.getDefaultState();
        for (int size : new int[]{0, 257}) {
            var writes = new OreWrites((x,y,z) -> rock);
            assertThrows(IllegalStateException.class, () -> writes.scheduleSpring(1, -48, 3));
            writes.set(17, 0, 0, lava);
            writes.set(1, -48, 3, lava);
            writes.scheduleSpring(1, -48, 3);
            writes.set(4, 0, 5, lava);
            writes.scheduleSpring(4, 0, 5);
            writes.set(4, 0, 5, Blocks.BLACKSTONE.getDefaultState());
            writes.set(4, 0, 5, lava);
            int y = 1;
            for (var state : Registries.BLOCK.stream().flatMap(b -> b.getStateManager().getStates().stream())
                    .filter(s -> s != rock && s != lava).limit(size).toList()) writes.set(-1, y++, 0, state);
            var frozen = writes.freeze(-64);
            writes.set(1, -48, 3, rock);
            int i = frozen.start(4);
            assertEquals(16, frozen.y(i));
            assertTrue(frozen.spring(i));
            assertFalse(frozen.spring(i+1));
            assertFalse(frozen.spring(frozen.start(5)));
            assertFalse(writes.freeze(-64).spring(size));
        }
    }

    @Test void vineMarksSurviveColumnScatterAndDirectEncodingWithoutTaggingForeignStates() {
        for (int size : new int[]{0, 257}) {
            var writes = new OreWrites((x, y, z) -> Blocks.AIR.getDefaultState());
            var tip = Blocks.WEEPING_VINES.getDefaultState();
            writes.setVine(17, -22, -1, tip);
            writes.set(1, -22, 15, tip);
            int y = 1;
            for (var state : Registries.BLOCK.stream().flatMap(b -> b.getStateManager().getStates().stream())
                    .filter(s -> !s.isAir()).limit(size).toList()) writes.set(-1, y++, 0, state);
            var frozen = writes.freeze(0);
            int index = frozen.start(2);
            assertTrue(frozen.vine(index));
            assertEquals(-22, frozen.y(index));
            assertSame(tip, frozen.state(index));
            assertFalse(frozen.vine(frozen.start(4)));
            writes.set(17, -22, -1, Blocks.BLACKSTONE.getDefaultState());
            assertFalse(writes.freeze(0).hasVines(2));
            assertTrue(frozen.hasVines(2));
        }
    }

    @Test void everyVisibleVineIncludesClaimsAgainstItsHiddenTail() {
        for (int bottom : new int[]{-256, 0, 256}) for (int remainder = 0; remainder < 128; remainder++) {
            int aligned = bottom - remainder;
            int first = ExtensionOreGeneration.firstBand(aligned, 128, bottom - NetherVines.LENGTH + 1);
            assertEquals(remainder < 32 ? aligned - 128 : aligned, first);
            assertEquals(remainder < 16 ? aligned - 128 : aligned,
                    ExtensionOreGeneration.firstBand(aligned, 128, bottom));
        }
    }

    @Test void ordinaryContributionsFitWithoutIncreasingTheBudget() {
        var writes = new Long2ObjectLinkedOpenHashMap<BlockState>();
        for (int i = 0; i < 10000; i++) writes.put(BlockPos.asLong(i & 15, i >> 8, i >> 4 & 15),
                Blocks.DIAMOND_ORE.getDefaultState());
        var data = freeze(writes, 0, (x,y,z) -> Blocks.STONE.getDefaultState());
        assertTrue(data.bytes() < 32000);
        assertEquals(10000, data.end(4) - data.start(4));
    }

    @Test void freezingRepeatedVeinsAvoidsFullWidthStagingArrays() {
        if (!(java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean)
                || !bean.isThreadAllocatedMemoryEnabled()) return;
        var host = Blocks.STONE.getDefaultState();
        var ore = Blocks.DIAMOND_ORE.getDefaultState();
        var writes = new OreWrites((x,y,z) -> host);
        for (int i = 0; i < 8192; i++) writes.set(i & 15, (i >> 8) - 16, (i >> 4) & 15, ore);
        for (int i = 0; i < 16; i++) writes.freeze(0);
        long thread = Thread.currentThread().getId();
        long start = bean.getThreadAllocatedBytes(thread);
        int total = 0;
        for (int i = 0; i < 32; i++) total += writes.freeze(0).end(4);
        long bytes = (bean.getThreadAllocatedBytes(thread) - start) / 32;
        assertEquals(32 * 8192, total);
        // Two position bytes and one palette byte per change, plus bounded palette scratch.
        assertTrue(bytes < 3 * 8192 + 8192, "bytes allocated per freeze: " + bytes);
    }

    @Test void paletteOverflowPreservesInterleavedColumnsAndIgnoresUndoneWrites() {
        var host = Blocks.STONE.getDefaultState();
        var states = Registries.BLOCK.stream().flatMap(b -> b.getStateManager().getStates().stream())
                .filter(s -> s != host).limit(257).toList();
        for (int count : new int[]{255, 256, 257}) {
            var writes = new OreWrites((x,y,z) -> host);
            for (int row = 0; row < 3; row++) for (int i = 0; i < count; i++) {
                int column = i % 9;
                int x = (column % 3 - 1) * 16 + (i & 15), z = (column / 3 - 1) * 16 + row;
                int y = (i >> 4) - 20;
                writes.set(x, y, z, states.get(i));
                if (row == 1) writes.set(x, y, z, host);
            }
            var data = writes.freeze(-20);
            assertEquals(count * 2, data.end(8));
            if (count <= 256) assertTrue(data.bytes() < 8192);
            for (int column = 0; column < 9; column++) {
                int at = data.start(column);
                for (int row : new int[]{0, 2}) for (int i = column; i < count; i += 9) {
                    assertEquals(i & 15, data.x(at));
                    assertEquals(i >> 4, data.y(at));
                    assertEquals(row, data.z(at));
                    assertSame(host, data.host(at));
                    assertSame(states.get(i), data.state(at++));
                }
                assertEquals(data.end(column), at);
            }
        }
    }

    @Test void repeatedStatePairsPreserveAllHeightBitsAndOrder() {
        var writes = new Long2ObjectLinkedOpenHashMap<BlockState>();
        var stone = Blocks.STONE.getDefaultState();
        var other = Blocks.DEEPSLATE.getDefaultState();
        var ore = Blocks.GOLD_ORE.getDefaultState();
        for (int y = -2048; y < 2048; y++)
            writes.put(BlockPos.asLong(y & 15, y, (y >> 4) & 15), ore);
        var data = freeze(writes, -2032, (x,y,z) -> (y & 1) == 0 ? stone : other);
        assertEquals(4096, data.end(4));
        for (int i = 0; i < 4096; i++) {
            assertEquals(i - 16, data.y(i));
            assertEquals(i & 15, data.x(i));
            assertEquals(i >> 4 & 15, data.z(i));
            assertSame((i & 1) == 0 ? stone : other, data.host(i));
            assertSame(ore, data.state(i));
        }
    }

    @Test void unusualRegistriesDoNotTruncateStateIdentities() {
        var writes = new Long2ObjectLinkedOpenHashMap<BlockState>();
        var host = Blocks.STONE.getDefaultState();
        var states = Registries.BLOCK.stream().flatMap(b -> b.getStateManager().getStates().stream())
                .filter(s -> s != host).limit(600).toList();
        assertEquals(600, states.size());
        for (int i = 0; i < states.size(); i++) writes.put(BlockPos.asLong(0, i - 300, 0), states.get(i));
        var data = freeze(writes, -300, (x,y,z) -> host);
        for (int i = 0; i < states.size(); i++) {
            assertSame(host, data.host(i)); assertSame(states.get(i), data.state(i)); assertEquals(i, data.y(i));
        }
    }
}
