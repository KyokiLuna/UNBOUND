package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.tick.SimpleTickScheduler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class VeinTrialTest {
    @Test void directBatchRejectsInvalidInputsBeforeWritingAndReportsExactCapacity() {
        var storage = ByteBuffer.allocateDirect(4096).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 64; i++) storage.putDouble(i * 8, 4.0);
        for (int i = 512; i < storage.capacity(); i++) storage.put(i, (byte)0x5a);
        assertTrue(batch(null, 16) < 0);
        assertTrue(batch(ByteBuffer.allocate(4096), 16) < 0);
        assertTrue(batch(storage.asReadOnlyBuffer().order(ByteOrder.nativeOrder()), 16) < 0);
        assertTrue(batch(storage.duplicate().position(16).order(ByteOrder.nativeOrder()), 16) < 0);
        assertTrue(batch(storage.duplicate().limit(512).order(ByteOrder.nativeOrder()), 16) < 0);
        assertTrue(batch(storage.slice(0, 511).order(ByteOrder.nativeOrder()), 16) < 0);
        assertTrue(batch(storage.slice(1, 1024).order(ByteOrder.nativeOrder()), 16) < 0);
        assertTrue(batch(storage.slice(0, 513).order(ByteOrder.nativeOrder()), 16) < 0);
        assertTrue(batch(storage, -1) < 0);
        assertTrue(batch(storage, 65) < 0);
        assertTrue(batch(ByteBuffer.allocateDirect(33282).order(ByteOrder.nativeOrder()), 0) < 0);
        assertTrue(VeinTrial.collectDirect(storage, 64, 5, 18, 6, 6, 6, 6,
                0, 0, 0, 27, 14, 0, 32) < 0);
        storage.putDouble(0, Double.NaN);
        assertTrue(batch(storage, 64) < 0);
        storage.putDouble(0, 4.0);
        assertTrue(VeinTrial.collectDirect(storage, 64, Double.POSITIVE_INFINITY, 5, 5, 5, 5, 5,
                0, 0, 0, 26, 14, 0, 32) < 0);
        assertEquals(0, batch(storage, 0));
        var reversed = ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
        assertTrue(batch(storage.duplicate().order(reversed), 16) < 0);
        int needed = batch(storage.slice(0, 512).order(ByteOrder.nativeOrder()), 64);
        assertTrue(needed > 256);
        for (int i = 512; i < storage.capacity(); i++) assertEquals((byte)0x5a, storage.get(i));
        assertEquals(needed, batch(storage.slice(0, 514).order(ByteOrder.nativeOrder()), 64));
        for (int i = 514; i < storage.capacity(); i++) assertEquals((byte)0x5a, storage.get(i));
        assertEquals(needed, batch(storage, 64));
        for (int i = 0; i < 64; i++) assertEquals(4.0, storage.getDouble(i * 8));
        for (int i = 512 + 2 * needed; i < storage.capacity(); i++) assertEquals((byte)0x5a, storage.get(i));
    }

    private static int batch(ByteBuffer storage, int n) {
        return VeinTrial.collectDirect(storage, n, 5, 18, 6, 6, 6, 6, 0, 0, 0, 26, 14, 0, 32);
    }

    @BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    static final class Oracle extends OreFeature {
        Oracle() { super(OreFeatureConfig.CODEC); }
        boolean place(StructureWorldAccess world, Xoroshiro128PlusPlusRandom random, OreFeatureConfig config, int y) {
            return generateVeinPart(world, random, config, 10, 6, 8, 8, y, y + 1, 4, y - 4, 4, 8, 8);
        }
        void run(StructureWorldAccess world, net.minecraft.util.math.random.Random random,
                OreFeatureConfig config, double a, double b, double c, double d, double e, double f,
                int x, int y, int z, int width, int height) {
            assertFalse(generateVeinPart(world, random, config, a,b,c,d,e,f, x,y,z,width,height));
        }
    }

    @Test void nativeOrderAndRandomStateMatchMinecraftAcrossClipPlanesAndAllStockSizes() {
        var expected = new ArrayList<BlockPos>();
        var actual = new ArrayList<BlockPos>();
        int[] clip = new int[2];
        var world = (StructureWorldAccess) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isOutOfHeightLimit": return (int)args[0] < clip[0] || (int)args[0] >= clip[1];
                        case "isValidForSetBlock":
                            expected.add(((BlockPos)args[0]).toImmutable());
                            return false;
                        default: throw new AssertionError(method);
                    }
                });
        var oracle = new Oracle();
        var positions = new java.util.Random(217238);
        var scratch = new VeinTrial();
        int largest = 0;
        for (int n = 0; n <= 64; n++) for (int trial = 0; trial < 128; trial++) {
            var cfg = new OreFeatureConfig(List.of(), n);
            long seed = positions.nextLong();
            var r1 = new Xoroshiro128PlusPlusRandom(seed);
            var r2 = new Xoroshiro128PlusPlusRandom(seed);
            expected.clear();
            actual.clear();
            int x = positions.nextInt(48)-16, y = positions.nextInt(4096)-2048, z = positions.nextInt(48)-16;
            clip[0] = trial % 3 == 0 ? y : -4096;
            clip[1] = trial % 3 == 1 ? y : 4096;
            float theta = positions.nextFloat() * (float)Math.PI;
            double dx = Math.sin(theta) * n / 8.0, dz = Math.cos(theta) * n / 8.0;
            int dy = y + positions.nextInt(3)-2, ey = y + positions.nextInt(3)-2;
            int halo = MathHelper.ceil(n/16f + .5f), w = MathHelper.ceil(n/8f) + halo, h = halo + 2;
            oracle.run(world,r1,cfg,x+dx,x-dx,z+dz,z-dz,dy,ey,x-w,y-h,z-w,2*w,2*h);
            int count = scratch.collect(r2,n,x+dx,x-dx,z+dz,z-dz,dy,ey,x-w,y-h,z-w,2*w,2*h,clip[0],clip[1]);
            largest = Math.max(largest, count);
            for (int i=0; i<count; i++) actual.add(scratch.point(i,x-w,y-h,z-w).toImmutable());
            assertEquals(expected, actual, "size " + n + " trial " + trial);
            assertEquals(r1.nextLong(),r2.nextLong());
        }
        assertTrue(largest > 256, "must grow the output and retry without redrawing");
    }

    @Test void placementsMatchNativeWritesExposureAndCustomIteration() {
        var oracle = new Oracle();
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var granite = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.GRANITE), Blocks.GOLD_ORE.getDefaultState());
        var stone = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState());
        var custom = new java.util.AbstractList<OreFeatureConfig.Target>() {
            @Override public int size() { return 2; }
            @Override public OreFeatureConfig.Target get(int i) { throw new AssertionError("custom iterator bypassed"); }
            @Override public java.util.Iterator<OreFeatureConfig.Target> iterator() { return List.of(granite, stone).iterator(); }
        };
        var targets = com.google.common.collect.ImmutableList.of(granite, stone);
        for (var rules : List.of(targets, custom)) for (float discard : new float[]{0, .5f, 1}) {
            var config = new OreFeatureConfig(rules, 16, discard);
            var control = new SectionWorld(biomes);
            var trial = new SectionWorld(biomes);
            int hits = 0;
            for (int i = 0; i < 96; i++) {
                int y = i % 16;
                var expected = new Xoroshiro128PlusPlusRandom(931 + i);
                var actual = new Xoroshiro128PlusPlusRandom(931 + i);
                boolean placed = oracle.place(control.world, expected, config, y);
                assertEquals(placed, VeinTrial.place(trial.world, actual, config,
                        10, 6, 8, 8, y, y + 1, 4, y - 4, 4, 8, 8));
                if (placed) hits++;
                assertEquals(expected.nextLong(), actual.nextLong());
                assertEquals(control.writes, trial.writes);
            }
            assertTrue(hits > 0 && hits < 96);
            for (int k = 0; k < 4096; k++)
                assertSame(control.state(k), trial.state(k));
        }
    }

    private record Write(int x, int y, int z, BlockState state) {}

    @Test void nestedFailureReleasesSectionAndLeavesOuterSequenceIntact() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME)
                .getOrThrow(BiomeKeys.PLAINS).value());
        var outer = new SectionWorld(biomes);
        var nested = new SectionWorld(biomes);
        var reference = new SectionWorld(biomes);
        var target = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.STONE), Blocks.IRON_ORE.getDefaultState());
        var rules = List.of(target);
        var normal = new OreFeatureConfig(rules, 16);
        var error = new IllegalStateException("expected nested failure");
        var failing = new OreFeatureConfig(new java.util.AbstractList<OreFeatureConfig.Target>() {
            @Override public int size() { return 1; }
            @Override public OreFeatureConfig.Target get(int i) { throw error; }
        }, 16);
        var intercepted = new java.util.AbstractList<OreFeatureConfig.Target>() {
            int calls;
            @Override public int size() { return 1; }
            @Override public OreFeatureConfig.Target get(int i) {
                if (calls++ == 0) {
                    assertSame(error, assertThrows(IllegalStateException.class, () -> place(nested, failing, 12)));
                    assertEquals(0, nested.locks);
                    assertEquals(1, outer.locks);
                    assertTrue(place(nested, normal, 12));
                }
                return rules.get(i);
            }
        };
        var oracle = new Oracle();
        assertTrue(oracle.place(reference.world, new Xoroshiro128PlusPlusRandom(931), normal, 6));
        assertTrue(place(outer, new OreFeatureConfig(intercepted, 16), 6));
        assertTrue(intercepted.calls > 1);
        assertEquals(reference.writes, outer.writes);
        assertEquals(0, outer.locks);
        assertEquals(0, nested.locks);
    }

    private static boolean place(SectionWorld region, OreFeatureConfig config, int y) {
        return VeinTrial.place(region.world, new Xoroshiro128PlusPlusRandom(931), config,
                10, 6, 8, 8, y, y + 1, 4, y - 4, 4, 8, 8);
    }


    private static final class SectionWorld {
        final List<Write> writes = new ArrayList<>();
        final ChunkSection section;
        int locks;
        final StructureWorldAccess world;

        SectionWorld(Registry<Biome> biomes) {
            section = new ChunkSection(biomes) {
                @Override public void lock() { super.lock(); locks++; }
                @Override public void unlock() { super.unlock(); locks--; }
                @Override public BlockState setBlockState(int x, int y, int z, BlockState state, boolean lock) {
                    writes.add(new Write(x, y, z, state));
                    return super.setBlockState(x, y, z, state, lock);
                }
            };
            for (int k = 0; k < 4096; k++) {
                var block = k % 17 == 0 ? Blocks.AIR : k % 3 == 0 ? Blocks.GRANITE : Blocks.STONE;
                section.setBlockState(k & 15, k >> 8, k >> 4 & 15, block.getDefaultState());
            }
            writes.clear();
            var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                    new SimpleTickScheduler<>(), new SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
            world = (StructureWorldAccess)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getHeight", "getTopY" -> 16;
                        case "getBottomY" -> 0;
                        case "getSectionIndex" -> (int)args[0] >> 4;
                        case "countVerticalSections" -> 1;
                        case "isOutOfHeightLimit" -> (int)args[0] < 0 || (int)args[0] >= 16;
                        case "isValidForSetBlock" -> !chunk.isOutOfHeightLimit((BlockPos)args[0]);
                        case "getChunk" -> {
                            assertEquals(0, args[0]);
                            assertEquals(0, args[1]);
                            yield chunk;
                        }
                        default -> throw new AssertionError(method);
                    });
        }

        BlockState state(int k) { return section.getBlockState(k & 15, k >> 8, k >> 4 & 15); }
    }
}
