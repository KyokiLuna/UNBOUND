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

    @Test void ordinaryContributionsFitWithoutIncreasingTheBudget() {
        var writes = new Long2ObjectLinkedOpenHashMap<BlockState>();
        for (int i = 0; i < 10000; i++) writes.put(BlockPos.asLong(i & 15, i >> 8, i >> 4 & 15),
                Blocks.DIAMOND_ORE.getDefaultState());
        var data = freeze(writes, 0, (x,y,z) -> Blocks.STONE.getDefaultState());
        assertTrue(data.bytes() < 32000);
        assertEquals(10000, data.end(4) - data.start(4));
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
