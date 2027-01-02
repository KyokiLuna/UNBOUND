package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.collect.ImmutableList;
import com.mojang.serialization.Lifecycle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.junit.jupiter.api.Test;

class GenerationWritesNativeFeatureTest {
    @Test void privateOreShortcutsRequireKnownHooksOnTheLoadedFeature() {
        WorldgenSampling.registries();
        assertTrue(OreFeatureHooks.canReplace(), "the unmodified test mod set must exercise the optimized path");
        String host = "dev.kyoki.unbound.worldgen.mixin.OreFeatureHostMixin";
        String height = "dev.kyoki.unbound.worldgen.mixin.OreHeightWitnessMixin";
        String trial = "dev.kyoki.unbound.perf.mixin.VeinTrialMixin";
        assertTrue(OreFeatureHooks.knownOnly(List.of(height, host, host, trial)));
        assertFalse(OreFeatureHooks.knownOnly(List.of()));
        assertFalse(OreFeatureHooks.knownOnly(List.of(host)));
        assertFalse(OreFeatureHooks.knownOnly(List.of(height)));
        for (String other : List.of("example.compat.SiteMixin", "other.OreFeatureHostMixin", host + "2")) {
            assertFalse(OreFeatureHooks.knownOnly(List.of(other, host, height)));
            assertFalse(OreFeatureHooks.knownOnly(List.of(height, host, trial, other)));
        }
    }

    @Test void nativePrivateVeinsMatchPublicTargetsOnNestedFailureAndRetry() {
        var ore = Blocks.IRON_ORE.getDefaultState();
        var registry = biomes();
        var feature = new OreFeature(OreFeatureConfig.CODEC);
        for (boolean pair : new boolean[]{false, true}) {
            var control = stoneChunk(registry, 0, 0);
            var privateChunk = stoneChunk(registry, 0, 0);
            var expected = Random.create(8731);
            var actual = Random.create(8731);
            var nestedRule = new BlockMatchRuleTest(pair ? Blocks.DIRT : Blocks.STONE) {
                boolean first = true;
                @Override public boolean test(BlockState state, Random random) {
                    if (first) {
                        first = false;
                        var failure = new IllegalStateException("nested target");
                        var nested = new BlockMatchRuleTest(pair ? Blocks.DIRT : Blocks.STONE) {
                            @Override public boolean test(BlockState nestedState, Random ignored) { throw failure; }
                        };
                        var context = new FeatureContext<>(Optional.empty(), privateWorld(stoneChunk(registry, 0, 0)),
                                null, Random.create(42), new BlockPos(8, 8, 8), new OreFeatureConfig(nested, ore, 16));
                        assertSame(failure, assertThrows(IllegalStateException.class, () -> feature.generate(context)));
                    }
                    return super.test(state, random);
                }
            };
            var rule = OreFeatureConfig.createTarget(nestedRule, ore);
            var second = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.STONE), ore);
            var targets = pair ? ImmutableList.of(rule, second)
                    : ImmutableList.of(rule);
            var config = new OreFeatureConfig(targets, 16, 0.35f);
            var pos = new BlockPos(8, 8, 8);
            var placement = new FeatureContext<>(Optional.empty(), privateWorld(privateChunk), null, actual, pos, config);
            var reference = new FeatureContext<>(Optional.empty(), placementWorld(control, false), null, expected, pos, config);
            for (int i = 0; i < 24; i++) {
                boolean placed = feature.generate(placement);
                assertEquals(feature.generate(reference), placed);
                if (i == 0) assertTrue(placed);
                assertEquals(expected.nextLong(), actual.nextLong());
            }
            assertFalse(nestedRule.first);
            for (int i = 0; i < 4096; i++)
                assertSame(control.getSection(0).getBlockState(i & 15, i >> 8, i >> 4 & 15),
                        privateChunk.getSection(0).getBlockState(i & 15, i >> 8, i >> 4 & 15));
        }
    }

    private static StructureWorldAccess privateWorld(ProtoChunk chunk) {
        return (StructureWorldAccess) Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class, PrivatePatchRegion.class},
                Proxy.getInvocationHandler(placementWorld(chunk, false)));
    }

    @Test void privateVeinsKeepCustomIteratorCallbacks() {
        var registry = biomes();
        var chunk = stoneChunk(registry, 0, 0);
        var ore = Blocks.IRON_ORE.getDefaultState();
        var rule = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.STONE), ore);
        var targets = new java.util.AbstractList<OreFeatureConfig.Target>() {
            int iterations;
            @Override public int size() { return 1; }
            @Override public OreFeatureConfig.Target get(int index) { throw new AssertionError("bypassed iterator"); }
            @Override public java.util.Iterator<OreFeatureConfig.Target> iterator() {
                iterations++;
                return List.of(rule).iterator();
            }
        };
        var config = new OreFeatureConfig(targets, 16);
        var context = new FeatureContext<>(Optional.empty(), privateWorld(chunk), null, Random.create(42),
                new BlockPos(8, 8, 8), config);
        assertTrue(new OreFeature(OreFeatureConfig.CODEC).generate(context));
        assertTrue(targets.iterations > 1);
    }

    @Test void resetAfterEarlyHitAndIndependentNestedIteration() {
        WorldgenSampling.registries();
        var a = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState());
        var b = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.DIRT), Blocks.GOLD_ORE.getDefaultState());
        var pair = ImmutableList.of(a, b);
        var outer = OreTargetCursor.start(pair);
        assertSame(a, outer.next());
        var nested = OreTargetCursor.start(pair);
        assertNotSame(nested, outer);
        assertSame(a, nested.next());
        assertSame(b, outer.next());
        assertFalse(outer.hasNext());
        assertThrows(java.util.NoSuchElementException.class, outer::next);
        assertSame(nested, nested.reset());
        assertSame(a, nested.next());
        assertSame(b, nested.next());
        assertNull(OreTargetCursor.start(List.of(a)));
        assertNull(OreTargetCursor.start(new java.util.ArrayList<>(pair)));
        assertNull(OreTargetCursor.start(ImmutableList.of(a, b, a)));
        assertNull(OreTargetCursor.start(ImmutableList.of()));
        var one = OreTargetCursor.start(ImmutableList.of(a));
        assertSame(a, one.next());
        assertFalse(one.hasNext());
        assertSame(a, one.reset().next());
    }

    @Test void rejectedOreSearchKeepsTheNativeRectangleAndThreeRandomDrawsWithoutPerColumnCaptures() {
        WorldgenSampling.registries();
        class Floor implements InvocationHandler {
            int firstX, firstZ, width, count;
            @Override public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                if (!method.getName().equals("getTopY") || args.length != 3 || args[0] != Heightmap.Type.OCEAN_FLOOR_WG
                        || (int)args[1] != firstX + count / width || (int)args[2] != firstZ + count % width)
                    throw new AssertionError("unexpected native column at " + count);
                count++;
                return -64;
            }
        }
        var floor = new Floor();
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, floor);
        var feature = new OreFeature(OreFeatureConfig.CODEC);
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        for (int pass = 0; pass < 3; pass++) {
            long allocated = 0, calls = 0;
            for (int size = 0; size <= 64; size++) {
                int radius = FeatureIsolation.oreRadius(size);
                var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), size);
                for (int sign : new int[]{1, -1}) {
                    var origin = new BlockPos(19 * sign, 48, -37 * sign);
                    floor.firstX = origin.getX() - radius;
                    floor.firstZ = origin.getZ() - radius;
                    floor.width = radius * 2 + 1;
                    var random = Random.create(42);
                    var expected = Random.create(42);
                    var placement = new FeatureContext<>(Optional.empty(), world, null, random, origin, config);
                    for (int n = 0; n < 8; n++) {
                        floor.count = 0;
                        long before = bean.getCurrentThreadAllocatedBytes();
                        boolean placed = feature.generate(placement);
                        allocated += bean.getCurrentThreadAllocatedBytes() - before;
                        assertFalse(placed);
                        assertEquals(floor.width * floor.width, floor.count);
                        calls += floor.count;
                        expected.nextFloat();
                        expected.nextInt(3);
                        expected.nextInt(3);
                        assertEquals(expected.nextLong(), random.nextLong());
                    }
                }
            }
            System.out.println("UNBOUND_ORE_HEIGHT calls=" + calls + " bytes=" + allocated);
            if (pass == 2) assertTrue(allocated < calls * 100, "allocated " + allocated + " bytes over " + calls + " columns");
        }
    }

    @Test void inferredFirstColumnAndMinimumMatchActualNativeVeinArgumentsForEveryCodecSize() {
        WorldgenSampling.registries();
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getTopY") && args.length == 3) return 256;
                    throw new AssertionError("unexpected native dependency " + method);
                });
        for (var origin : List.of(new BlockPos(23, 70, -13), new BlockPos(-17, -43, 47))) {
            var probe = new OreFeature(OreFeatureConfig.CODEC) {
                @Override protected boolean generateVeinPart(StructureWorldAccess region, Random random, OreFeatureConfig config,
                        double x1, double x2, double z1, double z2, double y1, double y2,
                        int x, int y, int z, int horizontal, int vertical) {
                    int size = config.size;
                    assertTrue(FeatureIsolation.firstOreColumn(origin, size, x, z));
                    assertFalse(FeatureIsolation.firstOreColumn(origin, size, x, z + 1));
                    assertFalse(FeatureIsolation.firstOreColumn(origin, size, x + 1, z));
                    assertFalse(FeatureIsolation.firstOreColumn(origin.mutableCopy(), size, x, z));
                    assertEquals(FeatureIsolation.oreMinimum(origin, size), y);
                    assertEquals(2 * FeatureIsolation.oreRadius(size), horizontal);
                    return true;
                }
            };
            for (int size = 0; size <= 64; size++) {
                var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), size);
                assertTrue(probe.generate(new FeatureContext<>(Optional.empty(), world, null, Random.create(42), origin, config)));
            }
            assertFalse(FeatureIsolation.firstOreColumn(origin, -1, 0, 0));
            assertFalse(FeatureIsolation.firstOreColumn(origin, 65, 0, 0));
        }
    }

    @Test void aCachedFloorWitnessAvoidsAHeightOnlyNeighborWithoutChangingNativeOre() {
        var ordinary = stockOreAtChunkEdge(false);
        var accelerated = stockOreAtChunkEdge(true);
        assertTrue(ordinary.placed());
        assertFalse(ordinary.writes().isEmpty());
        assertEquals(ordinary.placed(), accelerated.placed());
        assertEquals(ordinary.writes(), accelerated.writes());
        assertEquals(ordinary.nextRandom(), accelerated.nextRandom());
        long diagonal = ChunkPos.toLong(-1, -1);
        assertTrue(ordinary.opened().contains(diagonal));
        assertFalse(accelerated.opened().contains(diagonal));
    }

    @Test void onlyPrimedFloorsInsideTheNativeSearchCanSupplyAWitness() {
        var origin = new BlockPos(3, 8, 3);
        var center = stoneChunk(biomes(), 0, 0);
        var chunks = Map.of(center.getPos().toLong(), center);
        var type = Heightmap.Type.OCEAN_FLOOR_WG;
        assertFalse(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -1, 4, -1, 7, 7));
        assertFalse(center.hasHeightmap(type));
        Heightmap.populateHeightmaps(center, java.util.Set.of(type));
        assertTrue(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -1, 16, -1, 7, 7));
        assertFalse(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -1, 17, -1, 7, 7));
        assertFalse(FeatureIsolation.cachedOreFloorWitness(chunks, 0, 0, origin, -7, 4, -7, -1, -1));
    }

    private record EdgeOre(boolean placed, long nextRandom, java.util.Set<Long> opened,
                           Map<Long, List<Map.Entry<BlockPos, BlockState>>> writes) { }

    private static EdgeOre stockOreAtChunkEdge(boolean witness) {
        var biomes = biomes();
        var origin = new BlockPos(3, 8, 3);
        var loaded = new HashMap<Long, ProtoChunk>();
        var writes = new GenerationWrites();
        java.util.function.BiFunction<Integer, Integer, ProtoChunk> open = (x, z) -> loaded.computeIfAbsent(ChunkPos.toLong(x, z), key -> {
            var chunk = stoneChunk(biomes, x, z);
            Heightmap.populateHeightmaps(chunk, java.util.Set.of(Heightmap.Type.OCEAN_FLOOR_WG));
            writes.register(chunk);
            return chunk;
        });
        open.apply(0, 0);
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getBottomY": return 0;
                        case "getHeight": return 16;
                        case "isValidForSetBlock": return true;
                        case "getChunk": return open.apply((int)args[0], (int)args[1]);
                        case "getTopY":
                            if (method.getParameterCount() == 0) return InvocationHandler.invokeDefault(proxy, method, args);
                            // Pinned stock bounds for a size-16 ore at (3,8,3).
                            assertEquals(Heightmap.Type.OCEAN_FLOOR_WG, args[0]);
                            assertEquals(-1, args[1]);
                            assertEquals(-1, args[2]);
                            if (witness && FeatureIsolation.cachedOreFloorWitness(loaded, 0, 0, origin, -1, 4, -1, 7, 7)) return 4;
                            return open.apply(-1, -1).sampleHeightmap(Heightmap.Type.OCEAN_FLOOR_WG, 15, 15) + 1;
                    }
                    if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                    throw new AssertionError("Unexpected ore dependency: " + method);
                });
        var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), 16);
        var random = Random.create(42);
        var placement = new FeatureContext<>(Optional.empty(), world, null, random, origin, config);
        boolean placed = writes.call(() -> new OreFeature(OreFeatureConfig.CODEC).generate(placement));
        var ordered = new HashMap<Long, List<Map.Entry<BlockPos, BlockState>>>();
        for (long key : loaded.keySet()) {
            var changes = writes.intents(key);
            if (!changes.isEmpty()) ordered.put(key, List.copyOf(changes.entrySet()));
        }
        return new EdgeOre(placed, random.nextLong(), java.util.Set.copyOf(loaded.keySet()), ordered);
    }

    @Test void actualNativeOreSectionWritesAreAllRecordedWithoutRegionPlacement() {
        verifyPlacement(false);
    }

    @Test void scatteredOreAlsoRechecksItsHostBeforeReplay() {
        verifyPlacement(true);
    }

    @Test void failedNestedVeinRestoresTheWinningOuterHostWithoutRerolling() {
        var registry = biomes();
        class ReentrantSection extends ChunkSection {
            Runnable beforeWrite;
            RuntimeException afterWrite;

            ReentrantSection() {
                super(new PalettedContainer<>(net.minecraft.block.Block.STATE_IDS, Blocks.STONE.getDefaultState(),
                        PalettedContainer.PaletteProvider.BLOCK_STATE), new ChunkSection(registry).getBiomeContainer());
            }

            @Override public BlockState setBlockState(int x, int y, int z, BlockState state, boolean lock) {
                if (beforeWrite != null) {
                    var action = beforeWrite;
                    beforeWrite = null;
                    action.run();
                }
                var previous = super.setBlockState(x, y, z, state, lock);
                if (afterWrite != null) throw afterWrite;
                return previous;
            }
        }
        var outerSection = new ReentrantSection();
        var innerSection = new ReentrantSection();
        var outer = column(registry, 0, 0, outerSection);
        var inner = column(registry, 1, 0, innerSection);
        var recorder = new GenerationWrites(true);
        recorder.register(outer);
        recorder.register(inner);
        var feature = new OreFeature(OreFeatureConfig.CODEC);
        var rule = new BlockMatchRuleTest(Blocks.STONE);
        var ore = Blocks.IRON_ORE.getDefaultState();
        var config = new OreFeatureConfig(List.of(
                OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.GRANITE), ore),
                OreFeatureConfig.createTarget(rule, ore)), 16);
        int[] calls = {0};
        var custom = new BlockMatchRuleTest(Blocks.STONE) {
            @Override public boolean test(BlockState state, Random random) {
                assertNotNull(random, "a modded predicate cannot run again during replay");
                calls[0]++;
                return super.test(state, random);
            }
        };
        innerSection.afterWrite = new IllegalStateException("nested write");
        outerSection.beforeWrite = () -> {
            var placement = new FeatureContext<>(Optional.empty(), placementWorld(inner, false), null,
                    Random.create(42), new BlockPos(24, 8, 8), new OreFeatureConfig(custom, ore, 16));
            assertSame(innerSection.afterWrite, assertThrows(IllegalStateException.class, () -> feature.generate(placement)));
            assertSame(recorder, GenerationWrites.checkingHosts());
        };
        var placement = new FeatureContext<>(Optional.empty(), placementWorld(outer, false), null,
                Random.create(42), new BlockPos(8, 8, 8), config);
        recorder.call(() -> {
            assertTrue(feature.generate(placement));
            outerSection.setBlockState(0, 0, 0, Blocks.GOLD_ORE.getDefaultState(), false);
            return null;
        });
        assertNull(GenerationWrites.checkingHosts());
        var nested = recorder.freeze(inner.getPos().toLong());
        assertEquals(1, nested.size());
        var guard = nested.get(0).host();
        assertNotSame(custom, guard);
        assertTrue(guard.test(Blocks.STONE.getDefaultState(), null));
        assertFalse(guard.test(ore, null));
        assertEquals(1, calls[0]);
        var saved = recorder.freeze(outer.getPos().toLong());
        assertTrue(saved.size() > 3);
        for (var change : saved.subList(0, saved.size() - 1)) {
            assertSame(ore, change.state());
            assertSame(rule, change.host(), "the interrupted nested write leaked its host");
        }
        var plain = saved.get(saved.size() - 1);
        assertSame(Blocks.GOLD_ORE.getDefaultState(), plain.state());
        assertNull(plain.host(), "the completed vein leaked its host");
    }

    private static StructureWorldAccess placementWorld(ProtoChunk chunk, boolean scattered) {
        return (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(), new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getBottomY": return 0;
                case "getHeight": return 16;
                case "getTopY": if (args != null && args.length == 3) return 16; break;
                case "isValidForSetBlock": return !chunk.isOutOfHeightLimit((BlockPos)args[0]);
                case "getChunk":
                    assertEquals(chunk.getPos().x, args[0]); assertEquals(chunk.getPos().z, args[1]); return chunk;
                case "getBlockState": return chunk.getBlockState((BlockPos)args[0]);
                case "setBlockState":
                    if (scattered) return chunk.setBlockState((BlockPos)args[0], (BlockState)args[1], false) != null;
                    throw new AssertionError("native OreFeature must exercise its actual direct section path");
            }
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            throw new UnsupportedOperationException("Unexpected native ore dependency: " + method);
        });
    }

    private void verifyPlacement(boolean scattered) {
        var chunk = stoneChunk(biomes(), 0, 0);
        var before = FeatureIsolation.Contribution.Before.capture(chunk);
        var world = placementWorld(chunk, scattered);
        var config = new OreFeatureConfig(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState(), 16);
        var feature = scattered ? net.minecraft.world.gen.feature.Feature.SCATTERED_ORE : new OreFeature(OreFeatureConfig.CODEC);
        var writes = new GenerationWrites(true); writes.register(chunk);
        assertTrue(writes.call(() -> feature.generate(new FeatureContext<>(Optional.empty(), world, null, Random.create(42), new BlockPos(8, 8, 8), config))));
        var recorded = writes.intents(chunk.getPos().toLong());
        assertFalse(recorded.isEmpty());
        int actual = 0;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var pos = new BlockPos(x, y, z);
            if (!chunk.getBlockState(pos).isOf(Blocks.IRON_ORE)) continue;
            actual++;
            assertEquals(Blocks.IRON_ORE.getDefaultState(), recorded.get(pos), "native OreFeature125 writes the hooked section method");
        }
        assertEquals(actual, recorded.size());
        assertTrue(actual >= 3, "need both conflicts and an eligible host");
        var changes = FeatureIsolation.Contribution.between(before, chunk, writes.freeze(chunk.getPos().toLong()));
        var target = stoneChunk(biomes(), 0, 0);
        var positions = List.copyOf(recorded.keySet());
        target.setBlockState(positions.get(0), Blocks.RAIL.getDefaultState(), false);
        target.setBlockState(positions.get(1), Blocks.CAVE_AIR.getDefaultState(), false);
        changes.apply(null, target);
        assertTrue(target.getBlockState(positions.get(0)).isOf(Blocks.RAIL));
        assertTrue(target.getBlockState(positions.get(1)).isOf(Blocks.CAVE_AIR));
        for (var pos : positions.subList(2, actual)) assertTrue(target.getBlockState(pos).isOf(Blocks.IRON_ORE));
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return biomes;
    }

    private static ProtoChunk stoneChunk(Registry<Biome> biomes, int x, int z) {
        var blocks = new PalettedContainer<BlockState>(net.minecraft.block.Block.STATE_IDS, Blocks.STONE.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        var section = new ChunkSection(blocks, new ChunkSection(biomes).getBiomeContainer());
        return column(biomes, x, z, section);
    }

    private static ProtoChunk column(Registry<Biome> biomes, int x, int z, ChunkSection section) {
        return new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
    }
}
