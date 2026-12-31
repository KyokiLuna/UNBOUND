package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import net.minecraft.block.AbstractPlantStemBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.TwistingVinesFeatureConfig;
import org.junit.jupiter.api.Test;

class TwistingVinesTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    @Test void everySliceChecksTheEntireStrandIncludingHiddenSupportAndTip() {
        var air = Blocks.AIR.getDefaultState();
        var rock = Blocks.NETHERRACK.getDefaultState();
        var writes = new OreWrites((x,y,z) -> air);
        int column = OreContribution.column(0, 0);
        for (int y = 128; y <= 143; y++)
            writes.setFeature(1, y, 2, (y == 143 ? Blocks.TWISTING_VINES : Blocks.TWISTING_VINES_PLANT).getDefaultState(), true);
        var frozen = writes.freeze(0);
        assertTrue(frozen.hasVines(column));
        for (int row = 128; row <= 143; row++) for (int conflict = 126; conflict <= 143; conflict++) {
            int visible = row;
            var seen = new HashMap<Integer, BlockState>();
            var slice = new NetherVines(row, row + 1, y -> true, (x,y,z) -> {
                assertEquals(visible, y);
                return air;
            }, (x,y,z,state) -> seen.put(y, state));
            var rival = new OreWrites((x, y, z) -> air);
            rival.set(1, conflict, 2, rock);
            slice.reserve(rival.freeze(0), column, 0);
            assertEquals(frozen.end(column), slice.publish(frozen, column, 0, frozen.start(column)));
            if (conflict == 126) assertSame(frozen.state(frozen.start(column) + row - 128), seen.get(row));
            else assertTrue(seen.isEmpty());
        }
        writes.set(1, 135, 2, rock);
        var cut = writes.freeze(0);
        assertFalse(cut.hasVines(column));
        assertEquals(1, cut.end(column) - cut.start(column));
        assertSame(rock, cut.state(cut.start(column)));
    }

    @Test void nativeRisingStrandsMatchIndependentStorageAndRandomStreamAcrossEdges() {
        var config = new TwistingVinesFeatureConfig(8, 4, 8);
        int changes = 0, edges = 0, highest = 0, tips = 0;
        for (int seed = 0; seed < 128; seed++) {
            int floor = seed < 64 ? 0 : 126;
            var origin = new BlockPos((seed & 1) * 15, floor + 1, (seed & 2) == 0 ? 0 : 15);
            var substrate = switch (seed % 3) {
                case 0 -> Blocks.WARPED_NYLIUM;
                case 1 -> Blocks.WARPED_WART_BLOCK;
                default -> Blocks.NETHERRACK;
            };
            OreContribution.Host host = (x,y,z) -> y <= floor || y == floor + 1 && (x != origin.getX() || z != origin.getZ())
                    ? substrate.getDefaultState() : Blocks.AIR.getDefaultState();
            var expected = new HashMap<BlockPos, BlockState>();
            var overlay = new OreWrites(host);
            var reference = new Xoroshiro128PlusPlusRandom(seed);
            var random = new Xoroshiro128PlusPlusRandom(seed);
            assertTrue(Feature.TWISTING_VINES.generateIfValid(config, region(host, expected, null), null, reference, origin));
            assertTrue(Feature.TWISTING_VINES.generateIfValid(config, region(host, null, overlay), null, random, origin));
            assertEquals(reference.nextLong(), random.nextLong());
            var frozen = overlay.freeze(0);
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int column = OreContribution.column(dx, dz), x0 = dx * 16, z0 = dz * 16;
                var strands = new NetherVines(0, 144, y -> true,
                        (x,y,z) -> host.at(x0 + x, y, z0 + z),
                        (x,y,z,state) -> assertSame(expected.remove(new BlockPos(x0 + x, y, z0 + z)), state));
                for (int i = frozen.start(column); i < frozen.end(column);) {
                    assertTrue(frozen.vine(i));
                    int end = strands.publish(frozen, column, 0, i);
                    var tip = frozen.state(end - 1);
                    assertTrue(tip.isOf(Blocks.TWISTING_VINES));
                    int age = tip.get(AbstractPlantStemBlock.AGE);
                    assertTrue(age >= 17 && age <= 25);
                    tips++;
                    highest = Math.max(highest, frozen.y(end - 1));
                    if (dx != 0 || dz != 0) edges += end - i;
                    changes += end - i;
                    i = end;
                }
            }
            assertTrue(expected.isEmpty(), expected::toString);
        }
        System.out.println("UNBOUND_TWISTING changes=" + changes + " edges=" + edges + " tips=" + tips + " highest=" + highest);
        assertTrue(edges > 0 && changes > tips && tips > 0);
        assertEquals(143, highest);
    }

    private static StructureWorldAccess region(OreContribution.Host host, HashMap<BlockPos, BlockState> expected, OreWrites writes) {
        var limits = net.minecraft.world.HeightLimitView.create(0, 128);
        var type = StructureWorldAccess.class;
        return (StructureWorldAccess)Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            if (method.getParameterCount() == 0 && method.getReturnType() == int.class)
                return net.minecraft.world.HeightLimitView.class.getMethod(method.getName()).invoke(limits);
            if (method.isDefault()) return InvocationHandler.invokeDefault(self, method, args);
            var pos = (BlockPos)args[0];
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            assertTrue(x >= -16 && x < 32 && z >= -16 && z < 32 && y >= -1 && y < 144);
            if (args.length == 4 && args[1] instanceof BlockState state) {
                if (writes == null) expected.put(pos.toImmutable(), state);
                else writes.setFeature(x, y, z, state, true);
                return true;
            }
            if (method.getReturnType() == BlockState.class)
                return writes == null ? expected.getOrDefault(pos, host.at(x, y, z)) : writes.read(x, y, z);
            throw new AssertionError(method);
        });
    }
}
