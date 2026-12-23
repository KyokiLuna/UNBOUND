package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.collect.ImmutableList;
import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.BuriedTreasureGenerator;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.StructureWeightSampler;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.junit.jupiter.api.Test;

class AquiferNeighborhoodTest {
    static { WorldgenSampling.registries(); }
    private static final DensityFunctionTypes.Beardifying NO_BEARD = new DensityFunctionTypes.Beardifying() {
        @Override public double sample(NoisePos pos) { return 0; }
        @Override public double minValue() { return 0; }
        @Override public double maxValue() { return 0; }
    };
    private static final StructureAccessor NO_STRUCTURES = new StructureAccessor(null, null, null) {
        @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) { return ImmutableList.of(); }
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

    @Test void cellInterpolationKeepsVanillaLerp3Bits() {
        double from = -0x1.42592a3223f1ap-1, to = 0x1.bcae48238eed0p-3;
        assertNotEquals(Double.doubleToRawLongBits(MathHelper.lerp(0.75, from, to)),
                Double.doubleToRawLongBits(Math.fma(0.75, to - from, from)),
                "fixture distinguishes a fused operation");
        assertCellInterpolation(new double[]{from, to, from, to, from, to, from, to});
        assertCellInterpolation(new double[]{-0.0, 0.0, 0.0, -0.0, 0.0, -0.0, -0.0, 0.0});
        assertCellInterpolation(new double[]{-0.0, -0.0, -0.0, -0.0, -0.0, -0.0, -0.0, -0.0});
        assertCellInterpolation(new double[]{1e300, -1e300, 0.0, -0.0, -Double.MIN_VALUE,
                Double.MIN_VALUE, 0x1.0p-1000, -0x1.0p-1000});
        var random = new SplittableRandom(0x63656c6cL);
        for (int i = 0; i < 256; i++) {
            double[] corners = new double[8];
            for (int j = 0; j < corners.length; j++)
                corners[j] = Math.scalb(random.nextDouble(-1.0, 1.0), random.nextInt(-1060, 1000));
            assertCellInterpolation(corners);
        }
    }

    private static void assertCellInterpolation(double[] c) {
        double[] actual = new double[128];
        NativeCellInterpolation.fillCube(actual, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7]);
        int index = 0;
        for (int y = 7; y >= 0; y--) for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
            double expected = MathHelper.lerp3(x / 4.0, y / 8.0, z / 4.0, c[0], c[1], c[2], c[3],
                    c[4], c[5], c[6], c[7]);
            assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual[index++]));
        }
    }

    @Test void onlyExactNativeFactoryEmptyWeightsCertifyTheAddRoot() {
        var pos = new ChunkPos(0, 0);
        var coordinate = new DensityFunction.UnblendedNoisePos(8, 64, 8);
        var empty = StructureWeightSampler.createStructureWeightSampler(NO_STRUCTURES, pos);
        var terrain = DensityFunctionTypes.yClampedGradient(-16, -1, -1, 1);
        var nativeAdd = DensityFunctionTypes.add(terrain, empty);
        assertSame(nativeAdd, NativeStructureWeights.emptyAddition(nativeAdd));
        assertNull(NativeStructureWeights.emptyAddition(DensityFunctionTypes.add(empty, terrain)),
                "swapping operands changes native evaluation order");
        assertNull(NativeStructureWeights.emptyAddition(DensityFunctionTypes.mul(terrain, empty)));

        var opaque = new StructureWeightSampler(new ObjectArrayList<StructureWeightSampler.Piece>().iterator(),
                new ObjectArrayList<net.minecraft.structure.JigsawJunction>().iterator());
        assertEquals(0.0, opaque.sample(coordinate));
        assertNull(NativeStructureWeights.emptyAddition(DensityFunctionTypes.add(terrain, opaque)),
                "similar constructor arguments do not establish factory ownership");

        var structure = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE)
                .getOrThrow(StructureKeys.VILLAGE_PLAINS).value();
        var piece = new BuriedTreasureGenerator.Piece(new BlockPos(8, 64, 8));
        var start = new StructureStart(structure, pos, 0, new StructurePiecesList(List.of(piece)));
        var structures = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos chunk, Predicate<Structure> predicate) {
                return chunk.equals(pos) && predicate.test(structure) ? ImmutableList.of(start) : ImmutableList.of();
            }
        };
        var nonempty = StructureWeightSampler.createStructureWeightSampler(structures, pos);
        assertNotEquals(0.0, nonempty.sample(coordinate), "factory collected a real terrain-adapting piece");
        assertNull(NativeStructureWeights.emptyAddition(DensityFunctionTypes.add(terrain, nonempty)));

        var escaped = new AtomicReference<Consumer<? super StructureStart>>();
        var customStarts = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos chunk, Predicate<Structure> predicate) {
                return new AbstractList<StructureStart>() {
                    @Override public int size() { return 0; }
                    @Override public StructureStart get(int index) { throw new IndexOutOfBoundsException(index); }
                    @Override public void forEach(Consumer<? super StructureStart> action) { escaped.set(action); }
                };
            }
        };
        var unowned = StructureWeightSampler.createStructureWeightSampler(customStarts, pos);
        assertNotNull(escaped.get());
        assertNull(NativeStructureWeights.emptyAddition(DensityFunctionTypes.add(terrain, unowned)), "the factory consumer escaped");
        escaped.get().accept(start);
        assertNotEquals(0.0, unowned.sample(coordinate), "the retained consumer can append weight inputs");

        assertFalse(NativeStructureWeights.emptyFactoryInputs(new ObjectArrayList<>(List.of(1)).listIterator(1),
                new ObjectArrayList<>().iterator()), "at-end is not empty");
        var densities = new double[]{-0.0, 0.0, -Double.MIN_VALUE, 0.25, -0.75};
        var expected = densities.clone();
        for (int i = 0; i < expected.length; i++) expected[i] += empty.sample(coordinate);
        NativeStructureWeights.addZeros(densities);
        for (int i = 0; i < expected.length; i++)
            assertEquals(Double.doubleToRawLongBits(expected[i]), Double.doubleToRawLongBits(densities[i]));
        assertEquals(0L, Double.doubleToRawLongBits(densities[0]), "the native +0.0 clears the negative zero sign");
    }

    @Test void boundNativeCellCachesKeepAllValuesAndTheNativeCursor() throws Exception {
        var sampling = new WorldgenSampling(0x6970656c6c6572L);
        var logical = new LogicalChunkGenerator(sampling.biomes, sampling.settings,
                new net.minecraft.util.Identifier(WorldgenSampling.SPACE.value()), "normal");
        logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var fixture = new SolidFixture(context, logical.noise(context), sampling.settings);
        var pos = new ChunkPos(0, 0);
        var accelerated = fixture.sampler(true, StructureWeightSampler.createStructureWeightSampler(NO_STRUCTURES, pos));
        var scalar = fixture.sampler(false, StructureWeightSampler.createStructureWeightSampler(NO_STRUCTURES, pos));
        var cacheList = field(ChunkNoiseSampler.class, "caches");
        var phase = field(ChunkNoiseSampler.class, "isSamplingForCaches");
        var interpolatorList = field(ChunkNoiseSampler.class, "interpolators");
        var cursors = new ArrayList<Field>();
        for (var name : List.of("cellBlockX", "cellBlockY", "cellBlockZ", "index", "cacheOnceUniqueIndex",
                "sampleUniqueIndex", "startBlockX", "startBlockY", "startBlockZ"))
            cursors.add(field(ChunkNoiseSampler.class, name));
        context.run(() -> GenerationRawSource.isolated(() -> {
            var target = fixture.chunk();
            try (var fill = NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), target, -8, 48)) {
                assertNotNull(fill);
                var proof = ((NativeSolidCells.Input)accelerated).unbound$solidCellInput(target, -8, 48);
                assertNotNull(proof);
                assertNotNull(proof.emptyWeightAddition(), "constructor captured the actual native ADD with certified empty weights");
                NativeSolidCells.attach(accelerated, target);
                assertTrue(NativeSolidCells.ownsCellFill(accelerated));
                assertFalse(NativeSolidCells.ownsCellFill(scalar));
                accelerated.sampleStartDensity();
                scalar.sampleStartDensity();
                try {
                    accelerated.sampleEndDensity(0);
                    scalar.sampleEndDensity(0);
                    for (int y : new int[]{47, 35, 18, 7, 0}) for (int z = 0; z < 4; z++) {
                        accelerated.onSampledCellCorners(y, z);
                        scalar.onSampledCellCorners(y, z);
                        var actual = (List<?>)cacheList.get(accelerated);
                        var expected = (List<?>)cacheList.get(scalar);
                        assertEquals(expected.size(), actual.size());
                        for (int i = 0; i < actual.size(); i++) {
                            var a = ((ChunkNoiseSampler.CellCache)actual.get(i)).cache;
                            var e = ((ChunkNoiseSampler.CellCache)expected.get(i)).cache;
                            for (int j = 0; j < a.length; j++)
                                assertEquals(Double.doubleToRawLongBits(e[j]), Double.doubleToRawLongBits(a[j]));
                        }
                        for (var cursor : cursors)
                            assertEquals(cursor.get(scalar), cursor.get(accelerated), cursor.getName());
                    }

                    var interpolators = (List<?>)interpolatorList.get(accelerated);
                    var source = (ChunkNoiseSampler.DensityInterpolator)interpolators.get(0);
                    double[] values = new double[128];
                    assertFalse(NativeCellInterpolation.tryFill(accelerated, accelerated, source, values,
                            0, 1, 0, 1, 0, 1, 0, 1), "ordinary emission retains the scalar path");
                    phase.setBoolean(accelerated, true);
                    try {
                        assertFalse(fill.fillWithoutEmptyWeights(accelerated, proof.emptyWeightAddition(), values, accelerated),
                                "unowned cache arrays retain native ADD");
                        assertFalse(fill.fillWithoutEmptyWeights(accelerated, proof.emptyWeightAddition(), proof.density(), scalar),
                                "foreign appliers retain native ADD");
                        assertTrue(fill.fillWithoutEmptyWeights(accelerated, proof.emptyWeightAddition(), proof.density(), accelerated),
                                "the exact captured native ADD and cell are admitted");
                        assertTrue(NativeCellInterpolation.tryFill(accelerated, accelerated, source, values,
                                0, 1, 0, 1, 0, 1, 0, 1), "the actual bound cache applier is admitted");
                        assertFalse(NativeCellInterpolation.tryFill(accelerated, scalar, source, values,
                                0, 1, 0, 1, 0, 1, 0, 1), "foreign appliers retain native dispatch");
                        assertFalse(NativeCellInterpolation.tryFill(accelerated, accelerated, source, values,
                                0, 1, 0, 1, 0, 1, 0, Double.MAX_VALUE), "unsafe intermediate ranges stay native");
                        try (var nested = NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), target, -8, 48)) {
                            assertNotNull(nested);
                            assertFalse(NativeCellInterpolation.tryFill(accelerated, accelerated, source, values,
                                    0, 1, 0, 1, 0, 1, 0, 1), "nested native fills cannot advance the outer cursor");
                        }
                    } finally { phase.setBoolean(accelerated, false); }
                } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
                finally {
                    accelerated.stopInterpolation();
                    scalar.stopInterpolation();
                }
            }
            assertFalse(NativeSolidCells.ownsCellFill(accelerated));
            return null;
        }));
    }

    @Test void rawNoiseFirstHeightsPreserveTheNativeMapsAndFluidOutput() {
        var sampling = new WorldgenSampling(0x686569676874L);
        var logical = new LogicalChunkGenerator(sampling.biomes, sampling.settings,
                new net.minecraft.util.Identifier(WorldgenSampling.SPACE.value()), "normal");
        logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var fixture = new SolidFixture(context, logical.noise(context), sampling.settings);
        var expected = fixture.populate(fixture.sampler(true), false);
        var actual = fixture.populate(fixture.sampler(true), true);
        for (var type : List.of(Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG)) {
            assertEquals(Heightmap.class, actual.getHeightmap(type).getClass(), "the transient writer never replaces the owning map");
            assertArrayEquals(expected.getHeightmap(type).asLongArray(), actual.getHeightmap(type).asLongArray());
        }
        assertTrue(Arrays.deepEquals(expected.getPostProcessingLists(), actual.getPostProcessingLists()),
                "native fluid postprocessing and ordering are untouched");
        var block = new BlockPos.Mutable();
        for (int y = expected.getBottomY(); y < expected.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            block.set(x, y, z);
            assertSame(expected.getBlockState(block), actual.getBlockState(block), block::toString);
        }

        context.run(() -> GenerationRawSource.isolated(() -> {
            var sourceChunk = fixture.chunk();
            var sampler = fixture.sampler(true);
            NativeNoiseHeightmaps.withPrivateSource(context, sourceChunk, true, () -> {
                try (var fill = NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), sourceChunk, -8, 48)) {
                    assertNotNull(fill);
                    var floorType = Heightmap.Type.OCEAN_FLOOR_WG;
                    var topType = Heightmap.Type.WORLD_SURFACE_WG;
                    var floor = sourceChunk.getHeightmap(floorType);
                    var top = sourceChunk.getHeightmap(topType);
                    var firstFloor = NativeNoiseHeightmaps.writer(sourceChunk, floorType, floor, sampler);
                    var firstTop = NativeNoiseHeightmaps.writer(sourceChunk, topType, top, sampler);
                    assertNotSame(floor, firstFloor);
                    assertNotSame(top, firstTop);
                    var water = Blocks.WATER.getDefaultState();
                    var stone = Blocks.STONE.getDefaultState();
                    assertFalse(firstFloor.trackUpdate(15, 60, 15, water));
                    assertTrue(firstTop.trackUpdate(15, 60, 15, water));
                    assertTrue(firstFloor.trackUpdate(15, 59, 15, stone));
                    assertFalse(firstTop.trackUpdate(15, 59, 15, stone));
                    assertFalse(firstFloor.trackUpdate(15, 58, 15, stone));
                    assertEquals(60, floor.get(15, 15), "the real map is updated immediately");
                    assertEquals(61, top.get(15, 15));
                    assertEquals(sourceChunk.getBottomY(), floor.get(15, 14));
                }
            });

            var prefilled = fixture.chunk();
            var map = prefilled.getHeightmap(Heightmap.Type.WORLD_SURFACE_WG);
            map.set(5, 5, 32);
            NativeNoiseHeightmaps.withPrivateSource(context, prefilled, true, () -> {
                try (var fill = NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), prefilled, -8, 48)) {
                    assertNotNull(fill);
                    assertSame(map, NativeNoiseHeightmaps.writer(prefilled, Heightmap.Type.WORLD_SURFACE_WG, map, fixture.sampler(true)));
                }
            });
            return null;
        }));
    }

    @Test void nativeSolidCellsKeepStateAcrossTheScalarBoundaryAndNestedFill() throws Exception {
        var fixture = solidFixture(0.375, true, false,
                DensityFunctionTypes.yClampedGradient(-16, -9, -1, 1));
        var accelerated = fixture.sampler(true);
        var scalar = fixture.sampler(false);
        var emission = (NativeSolidCells.Emission)accelerated;
        var sampleBlock = ChunkNoiseSampler.class.getDeclaredMethod("sampleBlockState");
        sampleBlock.setAccessible(true);
        var cursors = new ArrayList<Field>();
        for (var name : List.of("cellBlockX", "cellBlockY", "cellBlockZ", "startBlockX", "startBlockY", "startBlockZ",
                "sampleUniqueIndex", "cacheOnceUniqueIndex", "index"))
            cursors.add(field(ChunkNoiseSampler.class, name));
        var result = field(ChunkNoiseSampler.DensityInterpolator.class, "result");
        var interpolators = field(ChunkNoiseSampler.class, "interpolators");
        fixture.context().run(() -> GenerationRawSource.isolated(() -> {
            var target = fixture.chunk();
            try (var fill = NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), target, -8, 48)) {
                assertNotNull(fill);
                NativeSolidCells.attach(accelerated, target);
                accelerated.sampleStartDensity();
                scalar.sampleStartDensity();
                try {
                    accelerated.sampleEndDensity(0);
                    scalar.sampleEndDensity(0);
                    ((AquiferNeighborhood.Native)accelerated.getAquiferSampler()).unbound$fluidTick(true);
                    accelerated.onSampledCellCorners(7, 0);
                    scalar.onSampledCellCorners(7, 0);
                    assertTrue(emission.unbound$solidCell(), "equal-threshold bound qualifies inside the iron band");
                    assertFalse(accelerated.getAquiferSampler().needsFluidTick(), "positive branch clears earlier scheduling");
                    assertThrows(IllegalStateException.class, () -> {
                        try (var nested = NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), target, -8, 48)) {
                            assertNotNull(nested);
                            assertFalse(emission.unbound$solidCell(), "nested failure cannot consume the outer cell");
                            throw new IllegalStateException("fixture");
                        }
                    });
                    assertTrue(emission.unbound$solidCell(), "outer certification survives nested failure");

                    sampleCell(accelerated, sampleBlock, -8);
                    sampleCell(scalar, sampleBlock, -8);
                    assertFalse(emission.unbound$solidCell(), "native terminal block clears the cell");
                    for (var cursor : cursors) assertEquals(cursor.get(scalar), cursor.get(accelerated), cursor.getName());
                    var expected = (List<?>)interpolators.get(scalar);
                    var actual = (List<?>)interpolators.get(accelerated);
                    assertEquals(expected.size(), actual.size());
                    for (int slot = 0; slot < expected.size(); slot++)
                        assertEquals(Double.doubleToRawLongBits(result.getDouble(expected.get(slot))),
                                Double.doubleToRawLongBits(result.getDouble(actual.get(slot))));

                    accelerated.onSampledCellCorners(6, 0);
                    scalar.onSampledCellCorners(6, 0);
                    assertFalse(emission.unbound$solidCell(), "the adjacent mixed-density cell remains scalar");
                    for (int y = -9; y >= -16; y--) {
                        int delta = y + 16;
                        accelerated.interpolateY(y, delta / 8.0);
                        scalar.interpolateY(y, delta / 8.0);
                        accelerated.interpolateX(0, 0);
                        scalar.interpolateX(0, 0);
                        accelerated.interpolateZ(0, 0);
                        scalar.interpolateZ(0, 0);
                        assertSame(sampleBlock.invoke(scalar), sampleBlock.invoke(accelerated));
                        assertEquals(scalar.getAquiferSampler().needsFluidTick(), accelerated.getAquiferSampler().needsFluidTick());
                    }
                    accelerated.onSampledCellCorners(5, 1);
                    assertFalse(emission.unbound$solidCell(), "a negative cell remains scalar after the mixed cell");
                    accelerated.onSampledCellCorners(7, 1);
                    assertTrue(emission.unbound$solidCell(), "a subsequent solid cell obtains its own certificate");
                } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
                finally {
                    accelerated.stopInterpolation();
                    scalar.stopInterpolation();
                }
            }
            assertFalse(emission.unbound$solidCell(), "scope close revokes a prepared but unconsumed cell");
            assertNull(NativeSolidCells.open(Blender.getNoBlending(), fixture.noise(), target, -7, 47),
                    "clipped native geometry retains the original sampler");
            return null;
        }));
    }

    @Test void nativeSolidCellsHonorVeinEndpointsAndUnknownToggleWrappers() {
        assertTrue(NativeSolidCells.outsideVeins(-64, -61));
        assertTrue(NativeSolidCells.outsideVeins(-7, -1));
        assertTrue(NativeSolidCells.outsideVeins(51, 55));
        assertFalse(NativeSolidCells.outsideVeins(-61, -60));
        assertFalse(NativeSolidCells.outsideVeins(-8, -7));
        assertFalse(NativeSolidCells.outsideVeins(-1, 0));
        assertFalse(NativeSolidCells.outsideVeins(50, 51));
        assertTrue(NativeSolidCells.smallCorner(-0.375));
        assertFalse(NativeSolidCells.smallCorner(Math.nextUp(0.375)));
        assertFalse(NativeSolidCells.smallCorner(Double.NaN));
        for (double rejected : new double[]{-1.0, -0.0, 0.0, Double.NaN})
            assertFalse(NativeSolidCells.allPositive(new double[]{1.0, rejected, 1.0}));

        for (double toggle : new double[]{-1, 1}) {
            var fixture = solidFixture(toggle, true, false);
            var accelerated = fixture.sampler(true);
            var scalar = fixture.sampler(false);
            var actual = fixture.populate(accelerated);
            var expected = fixture.populate(scalar);
            var position = new BlockPos.Mutable();
            for (int y = -64; y < 320; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                position.set(x, y, z);
                assertSame(expected.getBlockState(position), actual.getBlockState(position), position::toString);
            }
            for (var type : List.of(Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG))
                assertArrayEquals(expected.getHeightmap(type).asLongArray(), actual.getHeightmap(type).asLongArray());
            assertTrue(Arrays.deepEquals(expected.getPostProcessingLists(), actual.getPostProcessingLists()));
            for (int y : toggle < 0 ? new int[]{-60, -8} : new int[]{0, 50}) {
                int materialized = 0;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                    if (actual.getBlockState(position.set(x, y, z)) != fixture.settings().value().defaultBlock()) materialized++;
                assertTrue(materialized > 0, "the native ore sampler contributes on inclusive Y=" + y);
            }
        }
        var wrapped = solidFixture(0.375, true, true);
        var absent = solidFixture(0.375, false, false);
        assertNull(((NativeSolidCells.Input)wrapped.sampler(true)).unbound$solidCellInput(wrapped.chunk(), -8, 48));
        assertNull(((NativeSolidCells.Input)absent.sampler(false)).unbound$solidCellInput(absent.chunk(), -8, 48));
        assertNotNull(((NativeSolidCells.Input)absent.sampler(true)).unbound$solidCellInput(absent.chunk(), -8, 48));
    }

    private static void sampleCell(ChunkNoiseSampler sampler, java.lang.reflect.Method sampleBlock, int baseY)
            throws ReflectiveOperationException {
        for (int y = 7; y >= 0; y--) {
            sampler.interpolateY(baseY + y, y / 8.0);
            for (int x = 0; x < 4; x++) {
                sampler.interpolateX(x, x / 4.0);
                for (int z = 0; z < 4; z++) {
                    sampler.interpolateZ(z, z / 4.0);
                    assertNull(sampleBlock.invoke(sampler));
                    assertFalse(sampler.getAquiferSampler().needsFluidTick());
                }
            }
        }
    }

    private static SolidFixture solidFixture(double toggle, boolean veins, boolean wrapToggle) {
        return solidFixture(toggle, veins, wrapToggle, DensityFunctionTypes.constant(1));
    }

    private static SolidFixture solidFixture(double toggle, boolean veins, boolean wrapToggle, DensityFunction density) {
        var sampling = new WorldgenSampling(97);
        var defaults = sampling.settings.value();
        var router = defaults.noiseRouter();
        var oreToggle = DensityFunctionTypes.interpolated(DensityFunctionTypes.constant(toggle));
        var testRouter = new NoiseRouter(router.barrierNoise(), router.fluidLevelFloodednessNoise(),
                router.fluidLevelSpreadNoise(), router.lavaNoise(), router.temperature(), router.vegetation(), router.continents(),
                router.erosion(), router.depth(), router.ridges(), router.initialDensityWithoutJaggedness(),
                density, wrapToggle ? DensityFunctionTypes.cacheOnce(oreToggle) : oreToggle,
                DensityFunctionTypes.constant(-1), DensityFunctionTypes.constant(1));
        var shape = new net.minecraft.world.gen.chunk.GenerationShapeConfig(-64, 384, 1, 2);
        var settings = new ChunkGeneratorSettings(shape, defaults.defaultBlock(), defaults.defaultFluid(),
                testRouter, defaults.surfaceRule(), defaults.spawnTarget(), defaults.seaLevel(),
                defaults.mobGenerationDisabled(), true, veins, defaults.usesLegacyRandom());
        var registry = new SimpleRegistry<ChunkGeneratorSettings>(RegistryKeys.CHUNK_GENERATOR_SETTINGS, Lifecycle.stable());
        Registry.register(registry, ChunkGeneratorSettings.OVERWORLD, settings);
        var entry = registry.getEntry(ChunkGeneratorSettings.OVERWORLD).orElseThrow();
        var logical = new LogicalChunkGenerator(sampling.biomes, entry,
                new net.minecraft.util.Identifier(WorldgenSampling.SPACE.value()), "normal");
        logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = logical.context(FrameState.zero(WorldgenSampling.SPACE));
        return new SolidFixture(context, context.generator().noise(context), entry);
    }

    private record SolidFixture(GenerationContext context, NoiseConfig noise,
                                RegistryEntry<ChunkGeneratorSettings> settings) {
        private ProtoChunk chunk() { return AquiferNeighborhoodTest.chunk(new ChunkPos(0, 0), settings.value()); }

        private ChunkNoiseSampler sampler(boolean trusted) {
            return sampler(trusted, NO_BEARD);
        }

        private ChunkNoiseSampler sampler(boolean trusted, DensityFunctionTypes.Beardifying weights) {
            var target = chunk();
            var blender = Blender.getNoBlending();
            var fluids = CanonicalAquifer.fluids(settings.value());
            if (!trusted) return ChunkNoiseSampler.create(target, noise, weights, settings.value(), fluids, blender);
            return context.call(() -> ChunkNoiseSampler.create(target, noise, weights, settings.value(), fluids, blender));
        }

        private ProtoChunk populate(ChunkNoiseSampler sampler) {
            return populate(sampler, false);
        }

        private ProtoChunk populate(ChunkNoiseSampler sampler, boolean firstHeights) {
            var target = chunk();
            target.getOrCreateChunkNoiseSampler(ignored -> sampler);
            var generator = new NoiseChunkGenerator(context.generator().getBiomeSource(), settings);
            context.run(() -> GenerationRawSource.isolated(() -> {
                NativeNoiseHeightmaps.withPrivateSource(context, target, firstHeights, () ->
                        generator.populateNoise(Runnable::run, Blender.getNoBlending(), noise, NO_STRUCTURES, target).join());
                return null;
            }));
            return target;
        }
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

    @Test void barrierNoiseScratchIsPrivateResetAfterFailureAndSharedOnlyWithinOneSample() {
        var fluid = new AquiferSampler.FluidLevel(100, Blocks.STONE.getDefaultState());
        var point = new DensityFunction.UnblendedNoisePos(0, 0, 0);
        class Probe implements AquiferNeighborhood.Native {
            final long[] centers = {BlockPos.asLong(0, 0, 0)};
            MutableDouble first;
            int calls;
            boolean fail;
            @Override public long[] unbound$centers() { return centers; }
            @Override public int unbound$index(int x, int y, int z) { return 0; }
            @Override public AquiferSampler.FluidLevelSampler unbound$fluids() { return (x,y,z) -> fluid; }
            @Override public AquiferSampler.FluidLevel unbound$water(long center) { return fluid; }
            @Override public double unbound$density(DensityFunction.NoisePos pos, MutableDouble holder,
                    AquiferSampler.FluidLevel a, AquiferSampler.FluidLevel b) {
                if (calls++ == 0) {
                    first = holder;
                    assertTrue(Double.isNaN(holder.doubleValue()));
                    holder.setValue(0.625);
                    if (fail) throw new IllegalStateException("failed barrier sample");
                } else {
                    assertSame(first, holder);
                    assertEquals(0.625, holder.doubleValue());
                }
                return 0;
            }
            @Override public void unbound$fluidTick(boolean needed) { assertTrue(needed); }
            @Override public double unbound$tickThreshold() { return 0; }
            void sample(AquiferNeighborhood cache) {
                assertTrue(cache.begin());
                try {
                    assertFalse(cache.begin());
                    cache.warm(this, 0, 0, 0);
                    assertSame(Blocks.STONE.getDefaultState(), cache.apply(this, point, -1));
                    assertEquals(3, calls);
                } finally { cache.end(); }
            }
        }
        var owner = new AquiferNeighborhood();
        var failed = new Probe();
        failed.fail = true;
        assertThrows(IllegalStateException.class, () -> failed.sample(owner));
        var retry = new Probe();
        retry.sample(owner);
        assertSame(failed.first, retry.first, "one reusable holder for the guarded sampler");
        var other = new Probe();
        other.sample(new AquiferNeighborhood());
        assertNotSame(retry.first, other.first);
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
