package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.ConfiguredFeatures;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.SimpleBlockFeatureConfig;
import net.minecraft.world.gen.stateprovider.BlockStateProvider;
import org.junit.jupiter.api.Test;

class PrivatePatchTest {
    private static StructureWorldAccess region(boolean isolated, InvocationHandler access) {
        var type = StructureWorldAccess.class;
        return (StructureWorldAccess) Proxy.newProxyInstance(type.getClassLoader(),
                isolated ? new Class<?>[]{type, PrivatePatchRegion.class} : new Class<?>[]{type}, access);
    }

    @Test void nativePillarsMatchPrivateWritesAcrossAllFourEdgesAndTheLowerHalo() {
        var generator = DimensionGenerationProfileTest.generator("nether").forStorage(false, NetherExtensions.PILLARS);
        int bottom = -64, halo = ExtensionOreGeneration.SECTION_HALO;
        var limits = net.minecraft.world.HeightLimitView.create(bottom - halo, 128 + 2 * halo);
        var basalt = Blocks.BASALT.getDefaultState();
        int outside = 0, below = 0;
        for (int seed = 0; seed < 16; seed++) {
            var start = new BlockPos((seed & 1) * 15, 63, (seed & 2) == 0 ? 0 : 15);
            // Alternate an open shaft with a ledge where the footprint can descend three blocks.
            boolean ledge = (seed & 4) != 0;
            OreContribution.Host host = (x, y, z) -> y == 64 || ledge &&
                    (y == bottom - 8 || y == bottom - 4 && x == start.getX() && z == start.getZ())
                    ? Blocks.NETHERRACK.getDefaultState() : Blocks.AIR.getDefaultState();
            var expected = new java.util.LinkedHashMap<BlockPos, BlockState>();
            var writes = new OreWrites(host);
            var draws = new ArrayList<Long>();
            for (boolean isolated : List.of(false, true)) {
                var world = region(isolated, (self, method, args) -> {
                    if (method.getDeclaringClass().isInstance(limits)) return method.invoke(limits, args);
                    if (method.isDefault()) return InvocationHandler.invokeDefault(self, method, args);
                    var pos = (BlockPos)args[0];
                    int x = pos.getX(), y = pos.getY(), z = pos.getZ();
                    assertTrue(Math.abs(x - start.getX()) <= 3 && Math.abs(z - start.getZ()) <= 3);
                    if (method.getReturnType() == BlockState.class)
                        return isolated ? writes.read(x, y, z) : expected.getOrDefault(pos, host.at(x, y, z));
                    if (args.length == 4 && args[1] instanceof BlockState state) {
                        assertSame(basalt, state);
                        assertFalse(limits.isOutOfHeightLimit(pos));
                        if (isolated) writes.set(x, y, z, state);
                        else expected.put(pos.toImmutable(), state);
                        return true;
                    }
                    throw new AssertionError(method);
                });
                var random = new Xoroshiro128PlusPlusRandom(seed);
                assertTrue(Feature.BASALT_PILLAR.generateIfValid(
                        net.minecraft.world.gen.feature.DefaultFeatureConfig.INSTANCE, world, generator, random, start));
                draws.add(random.nextLong());
            }
            assertEquals(draws.get(0), draws.get(1));
            var frozen = writes.freeze(bottom);
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int column = OreContribution.column(dx, dz);
                for (int i = frozen.start(column); i < frozen.end(column); i++) {
                    var pos = new BlockPos(dx * 16 + frozen.x(i), bottom + frozen.y(i), dz * 16 + frozen.z(i));
                    assertSame(expected.remove(pos), frozen.state(i));
                    assertSame(host.at(pos.getX(), pos.getY(), pos.getZ()), frozen.host(i));
                    assertFalse(frozen.spring(i));
                    if (dx != 0 || dz != 0) outside++;
                    if (pos.getY() < bottom) below++;
                }
            }
            assertTrue(expected.isEmpty());
        }
        assertTrue(outside > 0 && below > 0);
        System.out.println("UNBOUND_PILLAR_WRITES outside=" + outside + " below=" + below);
    }

    @Test void heightmapHonorsCurrentWritesAndExcludesBothHalos() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var feature = ConfiguredFeatures.createRandomPatchFeatureConfig(Feature.SIMPLE_BLOCK,
                new SimpleBlockFeatureConfig(BlockStateProvider.of(Blocks.RED_MUSHROOM))).feature().value();
        var overlay = new java.util.HashMap<Integer, BlockState>();
        var region = region(true, (self, method, args) -> {
            if (method.getReturnType() == int.class && method.getParameterCount() == 0) return 160;
            if (method.getReturnType() != BlockState.class) throw new AssertionError(method);
            var p = (BlockPos)args[0];
            assertEquals(5, p.getX());
            assertEquals(14, p.getZ());
            assertTrue(p.getY() >= -64 && p.getY() < 64);
            return overlay.getOrDefault(p.getY(), Blocks.AIR.getDefaultState());
        });
        var placement = new SourceBandPlacement(region, generator, feature, -64, 128);
        var modifier = net.minecraft.world.gen.placementmodifier.HeightmapPlacementModifier.of(
                net.minecraft.world.Heightmap.Type.MOTION_BLOCKING);
        var random = new Xoroshiro128PlusPlusRandom(93275L);
        var origin = new BlockPos(5, -64, 14);
        assertTrue(modifier.getPositions(placement, random, origin).findFirst().isEmpty());
        overlay.put(-64, Blocks.NETHERRACK.getDefaultState());
        assertEquals(-63, modifier.getPositions(placement, random, origin).findFirst().orElseThrow().getY());
        overlay.put(63, Blocks.LAVA.getDefaultState());
        assertEquals(64, modifier.getPositions(placement, random, origin).findFirst().orElseThrow().getY());
        overlay.put(63, Blocks.BROWN_MUSHROOM.getDefaultState());
        assertEquals(-63, modifier.getPositions(placement, random, origin).findFirst().orElseThrow().getY());
    }

    @Test void rejectedFireAttemptsDoNotBuildAnEntirePlacementStreamPerBlock() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var config = ConfiguredFeatures.createRandomPatchFeatureConfig(Feature.SIMPLE_BLOCK,
                new SimpleBlockFeatureConfig(BlockStateProvider.of(Blocks.FIRE)), List.of(Blocks.NETHERRACK));
        var random = new Xoroshiro128PlusPlusRandom(93812L);
        var region = region(true, (self, method, args) -> {
            if (method.getReturnType() == BlockState.class) return Blocks.NETHERRACK.getDefaultState();
            if (method.getReturnType() == int.class) return 128;
            if (method.getReturnType() == boolean.class) return true;
            throw new AssertionError(method);
        });
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long thread = Thread.currentThread().getId();
        for (int i = 0; i < 64; i++) Feature.RANDOM_PATCH.generateIfValid(config, region, generator, random, BlockPos.ORIGIN);
        long start = bean.getThreadAllocatedBytes(thread);
        boolean placed = false;
        for (int i = 0; i < 128; i++)
            placed |= Feature.RANDOM_PATCH.generateIfValid(config, region, generator, random, BlockPos.ORIGIN);
        long bytes = bean.getThreadAllocatedBytes(thread) - start;
        assertFalse(placed);
        System.out.println("Bytes per rejected placement = " + bytes / (128 * config.tries()));
        assertTrue(bytes >= 0 && bytes < 128L * config.tries() * 160,
                "bytes per rejected placement: " + bytes / (128 * config.tries()));
    }

    @Test void nativeAndPrivatePatchesKeepReadWriteOrderAndRandomState() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var config = ConfiguredFeatures.createRandomPatchFeatureConfig(Feature.SIMPLE_BLOCK,
                new SimpleBlockFeatureConfig(BlockStateProvider.of(Blocks.FIRE)), List.of(Blocks.NETHERRACK));
        var baseline = new ArrayList<String>();
        for (boolean isolated : List.of(false, true)) {
            var trace = new ArrayList<String>();
            var placed = new java.util.HashSet<BlockPos>();
            var region = region(isolated, (self, method, args) -> {
                if (method.getReturnType() == int.class) return 128;
                var pos = (BlockPos)args[0];
                if (method.getReturnType() == BlockState.class) {
                    trace.add("read " + pos);
                    if (placed.contains(pos)) return Blocks.FIRE.getDefaultState();
                    return pos.getY() < 0 ? Blocks.NETHERRACK.getDefaultState() : Blocks.AIR.getDefaultState();
                }
                if (method.getReturnType() == boolean.class && args.length == 1) {
                    trace.add("valid " + pos);
                    return pos.getX() >= 0;
                }
                if (args.length == 3 && args[1] instanceof BlockState state) {
                    assertSame(Blocks.FIRE.getDefaultState(), state);
                    trace.add("write " + pos + " flags " + args[2]);
                    return placed.add(pos.toImmutable());
                }
                throw new AssertionError(method);
            });
            var random = new Xoroshiro128PlusPlusRandom(-3481L);
            for (int i = 0; i < 24; i++)
                trace.add("result " + Feature.RANDOM_PATCH.generateIfValid(config, region, generator, random, BlockPos.ORIGIN));
            trace.add("next " + random.nextLong());
            assertTrue(placed.size() > 10);
            if (isolated) assertEquals(baseline, trace);
            else baseline.addAll(trace);
        }
    }
}
