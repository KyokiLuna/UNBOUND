package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.structure.Structure;
import org.junit.jupiter.api.Test;

class AquiferNeighborhoodTest {
    static { WorldgenSampling.registries(); }
    private static final DensityFunctionTypes.Beardifying NO_BEARD = new DensityFunctionTypes.Beardifying() {
        @Override public double sample(NoisePos pos) { return 0; }
        @Override public double minValue() { return 0; }
        @Override public double maxValue() { return 0; }
    };
    private static final StructureAccessor NO_STRUCTURES = new StructureAccessor(null, null, null) {
        @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) { return List.of(); }
    };

    @Test void allPositiveNativeInterpolationDoesNotAllocateOrWarmANeighborhood() throws Exception {
        var sampling = new WorldgenSampling(97);
        var original = sampling.settings.value(); var router = original.noiseRouter();
        var positive = new net.minecraft.world.gen.noise.NoiseRouter(router.barrierNoise(), router.fluidLevelFloodednessNoise(),
                router.fluidLevelSpreadNoise(), router.lavaNoise(), router.temperature(), router.vegetation(), router.continents(),
                router.erosion(), router.depth(), router.ridges(), router.initialDensityWithoutJaggedness(),
                DensityFunctionTypes.constant(1), router.veinToggle(), router.veinRidged(), router.veinGap());
        var settings = new ChunkGeneratorSettings(new net.minecraft.world.gen.chunk.GenerationShapeConfig(-16, 32, 1, 2),
                original.defaultBlock(), original.defaultFluid(), positive, original.surfaceRule(), original.spawnTarget(),
                original.seaLevel(), original.mobGenerationDisabled(), original.hasAquifers(), false, original.usesLegacyRandom());
        var logical = new LogicalChunkGenerator(sampling.biomes, RegistryEntry.of(settings),
                new net.minecraft.util.Identifier(WorldgenSampling.SPACE.value()));
        logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = logical.context(FrameState.zero(WorldgenSampling.SPACE)); var noise = logical.noise(context);
        var target = chunk(new ChunkPos(0, 0), settings);
        var sampler = context.call(() -> ChunkNoiseSampler.create(target, noise, NO_BEARD, settings,
                CanonicalAquifer.fluids(settings), Blender.getNoBlending()));
        assertTrue(((AquiferNeighborhood.Source)sampler).unbound$nativeAquiferOwner(), "the actual trusted fast-path admission is available");
        target.getOrCreateChunkNoiseSampler(ignored -> sampler);
        var generator = new NoiseChunkGenerator(sampling.biomes, RegistryEntry.of(settings));
        context.run(() -> GenerationRawSource.isolated(() -> {
            generator.populateNoise(Runnable::run, Blender.getNoBlending(), noise, NO_STRUCTURES, target).join(); return null;
        }));
        var pos = new BlockPos.Mutable();
        for (int y = -16; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            assertEquals(settings.defaultBlock(), target.getBlockState(pos.set(x, y, z)));
        assertNull(neighborhood(sampler), "every native positive-density early return must avoid allocation and center probing");
        assertTrue(Arrays.stream(((AquiferNeighborhood.Native)sampler.getAquiferSampler()).unbound$centers())
                .allMatch(value -> value == Long.MAX_VALUE), "the native positive branch initializes no random centers");
    }

    @Test void fullNativeNoiseInterpolationKeepsEveryBlockAndFluidTickForSignedChunksAndBothOverworldPresets() throws Exception {
        var sampling = new WorldgenSampling(0x61717569666572L);
        for (var key : List.of(ChunkGeneratorSettings.OVERWORLD, ChunkGeneratorSettings.AMPLIFIED)) {
            var settings = sampling.lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(key);
            var logical = new LogicalChunkGenerator(sampling.biomes, settings, new net.minecraft.util.Identifier(WorldgenSampling.SPACE.value()));
            logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
            var context = logical.context(FrameState.zero(WorldgenSampling.SPACE));
            var noise = logical.noise(context);
            var generator = new NoiseChunkGenerator(sampling.biomes, settings);
            for (var pos : List.of(new ChunkPos(0, 0), new ChunkPos(-1, -1))) {
                var expected = chunk(pos, settings.value()); var actual = chunk(pos, settings.value());
                var fluids = CanonicalAquifer.fluids(settings.value());
                // Identical real native constructor arguments. Only the trusted logical constructor
                // captures admission; the independent control keeps the untouched native apply loop.
                var control = ChunkNoiseSampler.create(expected, noise, NO_BEARD, settings.value(), fluids, Blender.getNoBlending());
                var accelerated = context.call(() -> ChunkNoiseSampler.create(actual, noise, NO_BEARD, settings.value(), fluids, Blender.getNoBlending()));
                assertFalse(((AquiferNeighborhood.Source)control).unbound$nativeAquiferOwner());
                assertTrue(((AquiferNeighborhood.Source)accelerated).unbound$nativeAquiferOwner());
                expected.getOrCreateChunkNoiseSampler(ignored -> control);
                actual.getOrCreateChunkNoiseSampler(ignored -> accelerated);
                context.run(() -> GenerationRawSource.isolated(() -> {
                    generator.populateNoise(Runnable::run, Blender.getNoBlending(), noise, NO_STRUCTURES, expected).join();
                    generator.populateNoise(Runnable::run, Blender.getNoBlending(), noise, NO_STRUCTURES, actual).join();
                    return null;
                }));
                var mutable = new BlockPos.Mutable();
                for (int y = expected.getBottomY(); y < expected.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    mutable.set(pos.getStartX() + x, y, pos.getStartZ() + z);
                    assertEquals(expected.getBlockState(mutable), actual.getBlockState(mutable), key.getValue() + " " + mutable);
                }
                assertEquals(expected.getFluidTickScheduler().getTickCount(), actual.getFluidTickScheduler().getTickCount());
                assertTrue(Arrays.deepEquals(expected.getPostProcessingLists(), actual.getPostProcessingLists()));
                assertNull(neighborhood(control), "the native control must not allocate the accelerated neighborhood");
                assertNotNull(neighborhood(accelerated), "the real native interpolation driver must actually enter the installed hook");
                assertNotNull(field(AquiferNeighborhood.class, "centers").get(neighborhood(accelerated)),
                        "the real native driver must warm initialized centers");
                assertArrayEquals(((AquiferNeighborhood.Native)control.getAquiferSampler()).unbound$centers(),
                        ((AquiferNeighborhood.Native)accelerated.getAquiferSampler()).unbound$centers(), "native RNG center initialization order");
            }
        }
        assertNull(GenerationContext.current());
    }

    @Test void nativeApplyOracleKeepsGridBoundariesTiesEarlyReturnsNaNsAndCallbackOrder() throws Exception {
        var sampling = new WorldgenSampling(0x626f756e64617279L);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var noise = sampling.logical.noise(context); var settings = sampling.settings.value();
        int[] hits = {0};
        for (int chunk : new int[]{-1, 0}) {
            var expectedCalls = new ArrayList<Long>(); var actualCalls = new ArrayList<Long>();
            var expected = sampler(noise, settings, recording(expectedCalls), chunk * 16);
            var actual = sampler(noise, settings, recording(actualCalls), chunk * 16);
            var nativeExpected = expected.getAquiferSampler(); var nativeActual = actual.getAquiferSampler();
            var access = (AquiferNeighborhood.Native)nativeActual;
            var cache = new AquiferNeighborhood();
            context.run(() -> {
            for (int baseY : new int[]{-64, -49, -25, -13, -1, 11, 23, 47})
                for (int localX : new int[]{0, 3, 4, 5, 7, 15})
                    for (int localZ : new int[]{0, 3, 4, 5, 15})
                        for (int dy = 0; dy < 8; dy++) {
                            int x = chunk * 16 + localX, z = chunk * 16 + localZ, y = baseY + dy;
                            var point = new DensityFunction.UnblendedNoisePos(x, y, z);
                            for (double density : new double[]{-.75, -0.0, 0.0, Double.NaN, .125}) {
                                expectedCalls.clear(); actualCalls.clear();
                                BlockState a = nativeExpected.apply(point, density), b;
                                assertTrue(cache.begin());
                                try {
                                    if (cache.ready(x, y, z)) { hits[0]++; b = cache.apply(access, point, density); }
                                    else { b = nativeActual.apply(point, density); cache.warm(access, x, y, z); }
                                } finally { cache.end(); }
                                assertEquals(a, b, point + " density=" + density);
                                assertEquals(nativeExpected.needsFluidTick(), nativeActual.needsFluidTick());
                                assertEquals(expectedCalls, actualCalls, "all native fluid callbacks, in native order");
                            }
                        }
            });
            assertArrayEquals(((AquiferNeighborhood.Native)nativeExpected).unbound$centers(), access.unbound$centers());
            assertTrue(cache.begin()); assertFalse(cache.begin(), "a nested fluid callback cannot overwrite the active neighborhood"); cache.end();
            assertTrue(cache.begin()); cache.end();
        }
        assertTrue(hits[0] > 100, "the comparison must exercise the accelerated kernel, not only native misses");
    }

    @Test void nearestCandidatesKeepNativeLaterTieOrderAndSignedIntDistances() throws Exception {
        int[] ties = new int[12];
        int[] max = new int[12]; Arrays.fill(max, Integer.MAX_VALUE);
        int[] negative = new int[12]; Arrays.fill(negative, Integer.MAX_VALUE);
        negative[0] = Integer.MIN_VALUE + 2; negative[4] = Integer.MIN_VALUE; negative[9] = Integer.MIN_VALUE + 1;
        int[] decodedBoundary = new int[12]; Arrays.fill(decodedBoundary, Integer.MAX_VALUE);
        decodedBoundary[0] = (1 << 27) - 1; decodedBoundary[5] = 1 << 27; decodedBoundary[9] = (1 << 27) + 1;
        for (int[] distances : List.of(ties, max, negative, decodedBoundary)) {
            // Independent signed-int ordering oracle, with reverse candidate index for native >= ties.
            var expected = java.util.stream.IntStream.range(0, 12).boxed()
                    .sorted(java.util.Comparator.<Integer>comparingInt(index -> distances[index])
                            .thenComparing(java.util.Comparator.reverseOrder())).limit(3).toList();
            for (int[] xz : new int[][]{{0, 0}, {2, 3}, {-1, -2}}) {
                var cache = new AquiferNeighborhood();
                var centers = new long[192]; var horizontal = new int[192]; var ys = new int[192];
                int start = (((xz[0] & 3) << 2) | (xz[1] & 3)) * 12;
                for (int index = 0; index < 12; index++) {
                    centers[start + index] = BlockPos.asLong(index + 1, 0, -index);
                    horizontal[start + index] = distances[index];
                }
                field(AquiferNeighborhood.class, "centers").set(cache, centers);
                field(AquiferNeighborhood.class, "horizontalDistances").set(cache, horizontal);
                field(AquiferNeighborhood.class, "centerYs").set(cache, ys);
                var selected = new ArrayList<Long>(); var tick = new boolean[1];
                var fluid = new AquiferSampler.FluidLevel(100, Blocks.STONE.getDefaultState());
                var nativeAccess = new AquiferNeighborhood.Native() {
                    @Override public long[] unbound$centers() { throw new AssertionError("apply cannot create centers"); }
                    @Override public int unbound$index(int x, int y, int z) { throw new AssertionError("apply cannot reindex native centers"); }
                    @Override public AquiferSampler.FluidLevelSampler unbound$fluids() { return (x,y,z) -> fluid; }
                    @Override public AquiferSampler.FluidLevel unbound$water(long center) { selected.add(center); return fluid; }
                    @Override public double unbound$density(DensityFunction.NoisePos pos, org.apache.commons.lang3.mutable.MutableDouble holder,
                            AquiferSampler.FluidLevel a, AquiferSampler.FluidLevel b) { return 0; }
                    @Override public void unbound$fluidTick(boolean needed) { tick[0] = needed; }
                    @Override public double unbound$tickThreshold() { return 0; }
                };
                // Deliberate signed-overflow distance fixtures also retain native comparison semantics.
                assertEquals(Blocks.STONE.getDefaultState(), cache.apply(nativeAccess,
                        new DensityFunction.UnblendedNoisePos(xz[0], 0, xz[1]), -1));
                assertEquals(expected.stream().map(index -> centers[start + index]).toList(), selected);
                assertTrue(tick[0], "all three near-equal distances keep the unchanged native suffix");
            }
        }
    }

    @Test void foreignPositionsCarverCallsAndWeakOrForeignOwnersKeepTheNativeRoute() throws Exception {
        var sampling = new WorldgenSampling(91);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var noise = sampling.logical.noise(context);
        var nativeSampler = sampler(noise, sampling.settings.value(), CanonicalAquifer.fluids(sampling.settings.value()));
        var accelerated = context.call(() -> sampler(noise, sampling.settings.value(), CanonicalAquifer.fluids(sampling.settings.value())));
        assertTrue(((AquiferNeighborhood.Source)accelerated).unbound$nativeAquiferOwner());
        // Actual CARVERS calls this same original native AquiferSampler directly, outside the
        // ChunkNoiseSampler block-source invocation. Arbitrary NoisePos has the same native path.
        context.run(() -> {
            for (int y : new int[]{-63, -13, -1, 0, 12, 64}) {
                var pos = new DensityFunction.UnblendedNoisePos(4, y, 5);
                assertEquals(nativeSampler.getAquiferSampler().apply(pos, 0), accelerated.getAquiferSampler().apply(pos, 0));
                assertEquals(nativeSampler.getAquiferSampler().needsFluidTick(), accelerated.getAquiferSampler().needsFluidTick());
            }
        });
        assertNull(neighborhood(accelerated), "direct native CARVERS calls cannot allocate or warm this cache");
        // Exercise the installed lambda too, with a foreign NoisePos: the wrapper must
        // delegate the original native block source rather than assume sampler-local caches.
        var blockSources = field(ChunkNoiseSampler.class, "blockStateSampler");
        Object controlSource = blockSources.get(nativeSampler), acceleratedSource = blockSources.get(accelerated);
        var sample = controlSource.getClass().getDeclaredMethod("sample", DensityFunction.NoisePos.class);
        sample.setAccessible(true);
        for (int y : new int[]{-13, 0, 12, 64}) {
            var foreignPos = new DensityFunction.UnblendedNoisePos(4, y, 5);
            context.call(() -> {
                try { assertEquals(sample.invoke(controlSource, foreignPos), sample.invoke(acceleratedSource, foreignPos)); }
                catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
                return null;
            });
        }
        assertNull(neighborhood(accelerated), "foreign positions through the real native block source must stay native");
        var owner = (AquiferNeighborhood.Source)accelerated;
        var foreignOwner = new AtomicReference<Boolean>();
        Thread worker = new Thread(() -> foreignOwner.set(owner.unbound$nativeAquiferOwner())); worker.start(); worker.join();
        assertEquals(Boolean.FALSE, foreignOwner.get());
        var memo = field(ChunkNoiseSampler.class, "unbound$densityHashes").get(accelerated);
        ((WeakReference<?>)field(GenerationDensityHashes.Memo.class, "router").get(memo)).clear();
        assertFalse(owner.unbound$nativeAquiferOwner(), "clearing the original weak router must disable acceleration");
        assertNull(neighborhood(accelerated));
    }

    private static AquiferSampler.FluidLevelSampler recording(List<Long> calls) {
        var water = new AquiferSampler.FluidLevel(63, Blocks.WATER.getDefaultState());
        var lava = new AquiferSampler.FluidLevel(-54, Blocks.LAVA.getDefaultState());
        return (x, y, z) -> { calls.add(BlockPos.asLong(x, y, z)); return y < -54 ? lava : water; };
    }
    private static ChunkNoiseSampler sampler(net.minecraft.world.gen.noise.NoiseConfig noise,
            ChunkGeneratorSettings settings, AquiferSampler.FluidLevelSampler fluids) {
        return sampler(noise, settings, fluids, 0);
    }
    private static ChunkNoiseSampler sampler(net.minecraft.world.gen.noise.NoiseConfig noise,
            ChunkGeneratorSettings settings, AquiferSampler.FluidLevelSampler fluids, int start) {
        return new ChunkNoiseSampler(4, noise, start, start, settings.generationShapeConfig(), NO_BEARD, settings, fluids, Blender.getNoBlending());
    }
    private static ProtoChunk chunk(ChunkPos pos, ChunkGeneratorSettings settings) {
        Registry<Biome> registry = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(registry, entry.registryKey(), entry.value()));
        var shape = settings.generationShapeConfig();
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(shape.minimumY(), shape.height()), registry, null);
        chunk.setStatus(ChunkStatus.BIOMES); return chunk;
    }
    private static AquiferNeighborhood neighborhood(ChunkNoiseSampler sampler) throws Exception {
        return (AquiferNeighborhood)field(ChunkNoiseSampler.class, "unbound$aquiferNeighborhood").get(sampler);
    }
    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name); field.setAccessible(true); return field;
    }
}
