package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationProjection;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseParametersKeys;
import net.minecraft.world.gen.noise.NoiseRouter;
import org.junit.jupiter.api.Test;

class GenerationQuartCacheTest {
    @Test void installedNativeInterpolationMatchesOriginalCallbackPathAndCountersExactly() throws Exception {
        for (String profile : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = generator(profile);
            var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
            var noise = generator.noise(context); var settings = generator.settings().value();
            // No captured constructor authority: this control retains original List.forEach callbacks.
            var control = sampler(noise, settings, -16, 16);
            var actual = context.call(() -> sampler(noise, settings, -16, 16));
            assertFalse(((AquiferNeighborhood.Source)control).unbound$nativeAquiferOwner());
            assertTrue(((AquiferNeighborhood.Source)actual).unbound$nativeAquiferOwner());
            var expectedCallbacks = interpolationCallbacks(control); var observedCallbacks = interpolationCallbacks(actual);
            assertFalse(observedCallbacks.isEmpty()); assertEquals(expectedCallbacks.size(), observedCallbacks.size());
            for (var callback : observedCallbacks) assertInstanceOf(NativeInterpolation.Interpolator.class, callback);
            int height = settings.generationShapeConfig().verticalCellBlockCount();
            int cells = settings.generationShapeConfig().height() / height;
            int bottom = settings.generationShapeConfig().minimumY();
            context.run(() -> {
                control.sampleStartDensity(); actual.sampleStartDensity();
                try {
                    control.sampleEndDensity(0); actual.sampleEndDensity(0);
                    for (int cell : new int[]{0, cells / 2, cells - 1}) {
                        control.onSampledCellCorners(cell, 0); actual.onSampledCellCorners(cell, 0);
                        for (double dy : new double[]{-0.0, 0.0, .25, .75, 1.0}) {
                            control.interpolateY(bottom + cell * height + 1, dy);
                            actual.interpolateY(bottom + cell * height + 1, dy);
                            for (double dx : new double[]{-0.0, 0.0, .25, .75, 1.0}) {
                                control.interpolateX(-13, dx); actual.interpolateX(-13, dx);
                                for (double dz : new double[]{-0.0, 0.0, .25, .75, 1.0}) {
                                    control.interpolateZ(18, dz); actual.interpolateZ(18, dz);
                                    assertEquals(control.blockX(), actual.blockX());
                                    assertEquals(control.blockY(), actual.blockY());
                                    assertEquals(control.blockZ(), actual.blockZ());
                                    assertEquals(interpolationIndex(control), interpolationIndex(actual));
                                    for (int index = 0; index < expectedCallbacks.size(); index++)
                                        assertBits(expectedCallbacks.get(index).sample(control), observedCallbacks.get(index).sample(actual));
                                }
                            }
                        }
                    }
                } finally { control.stopInterpolation(); actual.stopInterpolation(); }
            });
        }
    }

    @Test void unknownInterpolationListsKeepTheirCallbacksPrefixStateAndNativeFailFast() throws Exception {
        var sampling = new WorldgenSampling(817); var generator = sampling.logical;
        var context = generator.context(FrameState.zero(WorldgenSampling.SPACE));
        var noise = generator.noise(context); var settings = generator.settings().value();
        var actual = context.call(() -> sampler(noise, settings, -16, 16));
        assertTrue(((AquiferNeighborhood.Source)actual).unbound$nativeAquiferOwner());
        actual.sampleStartDensity();
        try {
            var callbacks = interpolationCallbacks(actual);
            var field = ChunkNoiseSampler.class.getDeclaredField("interpolators"); field.setAccessible(true);
            var failure = new IllegalStateException("custom interpolation traversal");
            var calls = new AtomicInteger();
            field.set(actual, new java.util.AbstractList<ChunkNoiseSampler.DensityInterpolator>() {
                @Override public int size() { throw new AssertionError("unknown size callback"); }
                @Override public ChunkNoiseSampler.DensityInterpolator get(int index) { throw new AssertionError("unknown indexed callback"); }
                @Override public void forEach(java.util.function.Consumer<? super ChunkNoiseSampler.DensityInterpolator> action) {
                    calls.incrementAndGet(); throw failure;
                }
            });
            assertSame(failure, assertThrows(IllegalStateException.class, () -> actual.interpolateX(-11, .25)));
            assertEquals(-11, actual.blockX());
            assertSame(failure, assertThrows(IllegalStateException.class, () -> actual.interpolateY(63, .5)));
            assertEquals(63, actual.blockY());
            long previous = interpolationIndex(actual);
            assertSame(failure, assertThrows(IllegalStateException.class, () -> actual.interpolateZ(19, .75)));
            assertEquals(19, actual.blockZ()); assertEquals(previous + 1, interpolationIndex(actual));
            assertEquals(3, calls.get());
            field.set(actual, new java.util.ArrayList<ChunkNoiseSampler.DensityInterpolator>(callbacks) {
                @Override public void forEach(java.util.function.Consumer<? super ChunkNoiseSampler.DensityInterpolator> action) {
                    super.forEach(callback -> { action.accept(callback); add(null); });
                }
            });
            assertThrows(java.util.ConcurrentModificationException.class, () -> actual.interpolateZ(20, .125));
        } finally { actual.stopInterpolation(); }
    }

    @SuppressWarnings("unchecked")
    private static List<ChunkNoiseSampler.DensityInterpolator> interpolationCallbacks(ChunkNoiseSampler sampler) throws Exception {
        var field = ChunkNoiseSampler.class.getDeclaredField("interpolators"); field.setAccessible(true);
        return (List<ChunkNoiseSampler.DensityInterpolator>)field.get(sampler);
    }

    private static long interpolationIndex(ChunkNoiseSampler sampler) {
        try {
            var field = ChunkNoiseSampler.class.getDeclaredField("sampleUniqueIndex"); field.setAccessible(true);
            return field.getLong(sampler);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    @Test void actualNativeClimateKeepsOldBitsAtQuartArbitraryNegativeBorderAndSymbolicPagePoints() throws Exception {
        var huge = ExactInteger.parse("2^(10^100)");
        for (String profile : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = generator(profile);
            var space = new SpaceId(generator.logicalDimension().toString());
            var frames = new FrameState[]{FrameState.zero(space),
                    new FrameState(new SimulationOrigin(space, ExactInteger.ONE, ExactInteger.ONE.negate()), ExactInteger.ZERO).movedPages(-1),
                    new FrameState(new SimulationOrigin(space, huge.negate(), huge), ExactInteger.ZERO).movedPages(1)};
            for (var frame : frames) {
                var context = generator.context(frame); var noise = generator.noise(context);
                var settings = shifted(generator.settings().value(), context.yOffset());
                int startX = -16, startZ = 0;
                var control = context.call(() -> sampler(noise, settings, startX, startZ));
                var actual = context.call(() -> sampler(noise, settings, startX, startZ));
                var expected = context.call(() -> originalClimate(control, noise, settings));
                var observed = context.call(() -> nativeClimate(actual, noise, settings));
                if (!profile.equals("end")) assertInstanceOf(GenerationQuartCache.Points.class, observed.temperature(),
                        "the installed native climate hook must admit the real native shifted root");
                else assertFalse(observed.temperature() instanceof GenerationQuartCache.Points);
                var a = fields(expected); var b = fields(observed);
                context.run(() -> {
                    for (int y : new int[]{settings.generationShapeConfig().minimumY(), -1, 0, 1,
                            settings.generationShapeConfig().minimumY() + settings.generationShapeConfig().height() - 1})
                        for (int dx : new int[]{-4, 0, 1, 2, 3, 4, 15, 16, 20})
                            for (int dz : new int[]{0, 1, 3, 4, 15, 16}) {
                                var point = new DensityFunction.UnblendedNoisePos(startX + dx, y, startZ + dz);
                                for (int i = 0; i < a.length; i++) assertBits(a[i].sample(point), b[i].sample(point));
                            }
                    context.withCanonicalY(() -> {
                        for (int y : new int[]{-65, 0, 63, 319}) for (int dx : new int[]{0, 1, 4}) {
                            var point = new DensityFunction.UnblendedNoisePos(startX + dx, y, startZ + 4);
                            for (int i = 0; i < a.length; i++) assertBits(a[i].sample(point), b[i].sample(point));
                        }
                        return null;
                    });
                });
                assertNull(GenerationContext.current());
            }
        }
    }

    @Test void installedNativeCacheSamplesTemperatureOncePerQuartInsteadOfEveryVerticalBiomeCell() throws Exception {
        var sampling = new WorldgenSampling(71); var generator = sampling.logical;
        var context = generator.context(FrameState.zero(WorldgenSampling.SPACE));
        var noise = generator.noise(context); var settings = generator.settings().value();
        var local = worker(); var previous = local.get(); var calls = new AtomicInteger();
        // One slot forces the temperature noise to miss after its two offset children. This
        // counts actual leaf execution rather than mistaking raw-noise memo hits for the cache.
        local.set(new RawOffsetSamples.WorkerCache(553, (source, x, y, z) -> {
            if (source.noiseData().matchesKey(NoiseParametersKeys.TEMPERATURE)) calls.incrementAndGet();
            return source.noise() == null ? 0 : source.noise().sample(x, y, z);
        }));
        try {
            var control = context.call(() -> sampler(noise, settings, 4096, -8192));
            var actual = context.call(() -> sampler(noise, settings, 4096, -8192));
            var expected = context.call(() -> originalClimate(control, noise, settings));
            calls.set(0);
            var observed = context.call(() -> nativeClimate(actual, noise, settings));
            assertEquals(25, calls.get(), "native5x5 cache fills only the original physical quart samples");
            context.run(() -> {
                int before = calls.get();
                for (int section = 0; section < 24; section++) for (int x = 0; x < 4; x++)
                    for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                        observed.sample(1024 + x, -16 + section * 4 + y, -2048 + z);
                assertEquals(before, calls.get(), "all1536 biome cells reuse exact final temperature values");
                calls.set(0);
                for (int section = 0; section < 24; section++) for (int x = 0; x < 4; x++)
                    for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                        expected.sample(1024 + x, -16 + section * 4 + y, -2048 + z);
                assertEquals(1536, calls.get(), "the unchanged native control still executes every original leaf");
                var arbitrary = new DensityFunction.UnblendedNoisePos(4097, 63, -8191);
                assertBits(expected.temperature().sample(arbitrary), observed.temperature().sample(arbitrary));
            });
        } finally { local.set(previous); }
        assertNull(GenerationContext.current());
    }

    @Test void retainedNativeSamplersMatchOriginalLeavesAcrossSamplingResetAndActiveLifetimeChanges() throws Exception {
        var sampling = new WorldgenSampling(71); var generator = sampling.logical;
        var frame = FrameState.zero(WorldgenSampling.SPACE);
        var old = generator.context(frame); var oldNoise = generator.noise(old); var settings = generator.settings().value();
        var oldControl = old.call(() -> originalClimate(sampler(oldNoise, settings, 4096, -8192), oldNoise, settings));
        var oldCached = old.call(() -> nativeClimate(sampler(oldNoise, settings, 4096, -8192), oldNoise, settings));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed + 1);
        var fresh = generator.context(frame); var freshNoise = generator.noise(fresh);
        var freshControl = fresh.call(() -> originalClimate(sampler(freshNoise, settings, 4096, -8192), freshNoise, settings));
        var freshCached = fresh.call(() -> nativeClimate(sampler(freshNoise, settings, 4096, -8192), freshNoise, settings));
        var local = worker(); var previous = local.get(); var calls = new AtomicInteger();
        local.set(new RawOffsetSamples.WorkerCache(553, (source, x, y, z) -> {
            if (source.noiseData().matchesKey(NoiseParametersKeys.TEMPERATURE)) calls.incrementAndGet();
            return source.noise() == null ? 0 : source.noise().sample(x, y, z);
        }));
        try {
            // Original Leaf selects a matching active frame even when its sampling lifetime
            // differs. Preserve that behavior in both directions without changing Leaf itself.
            for (int x : new int[]{4096, 4100, 4108}) {
                var point = new DensityFunction.UnblendedNoisePos(x, 64, -8192);
                fresh.run(() -> {
                    double expected = oldControl.temperature().sample(point); calls.set(0);
                    assertBits(expected, oldCached.temperature().sample(point));
                    assertEquals(1, calls.get(), "old native sampler must use its original leaf under the fresh active context");
                });
                old.run(() -> {
                    double expected = freshControl.temperature().sample(point); calls.set(0);
                    assertBits(expected, freshCached.temperature().sample(point));
                    assertEquals(1, calls.get(), "fresh native sampler must use its original leaf under the retained old active context");
                });
            }
            // An absent active scope still selects the old Leaf fallback, and its old values
            // remain valid; reset alone must not reinterpret it through the live generator.
            var point = new DensityFunction.UnblendedNoisePos(4096, 64, -8192);
            double expected = oldControl.temperature().sample(point); calls.set(0);
            assertBits(expected, oldCached.temperature().sample(point));
            assertEquals(0, calls.get(), "no active replacement keeps the captured cached value valid");
        } finally { local.set(previous); }
        assertNull(GenerationContext.current());
    }

    @Test void unknownShapesNativeControlsAndPhysicalProjectionFailuresKeepTheOriginalPath() throws Exception {
        var sampling = new WorldgenSampling(71);
        var source = sampling.logical.tile(sampling.seed).config().getNoiseRouter().temperature();
        assertTrue(GenerationQuartCache.independent(source));
        var access = (GenerationQuartCache.Shifted)source;
        var constructor = source.getClass().getDeclaredConstructor(DensityFunction.class, DensityFunction.class,
                DensityFunction.class, double.class, double.class, DensityFunction.Noise.class);
        constructor.setAccessible(true);
        Method noiseAccessor = source.getClass().getDeclaredMethod("noise"); noiseAccessor.setAccessible(true);
        var originalNoise = (DensityFunction.Noise)invoke(noiseAccessor, source);
        for (double yScale : new double[]{-0.0, 1.0}) {
            var changed = (DensityFunction)constructor.newInstance(access.unbound$shiftX(), access.unbound$shiftY(),
                    access.unbound$shiftZ(), .25, yScale, originalNoise);
            assertFalse(GenerationQuartCache.independent(changed));
        }
        var customCalls = new AtomicInteger();
        DensityFunction custom = new DensityFunction.Base() {
            @Override public double sample(NoisePos pos) { customCalls.incrementAndGet(); return pos.blockY(); }
            @Override public double minValue() { return -4096; }
            @Override public double maxValue() { return 4096; }
            @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException(); }
        };
        var unknown = (DensityFunction)constructor.newInstance(custom, access.unbound$shiftY(), access.unbound$shiftZ(), .25, 0.0, originalNoise);
        assertFalse(GenerationQuartCache.independent(unknown)); assertEquals(0, customCalls.get());
        var vanilla = sampler(sampling.vanillaNoise, sampling.settings.value(), 0, 0);
        assertFalse(nativeClimate(vanilla, sampling.vanillaNoise, sampling.settings.value()).temperature() instanceof GenerationQuartCache.Points);

        var farY = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(),
                ExactInteger.parse("2^(10^100)")));
        var leafConstructor = Class.forName(LogicalNoise.class.getName() + "$Leaf").getDeclaredConstructor(GenerationContext.class,
                DensityFunction.class, double.class, double.class, int.class, int.class, boolean.class);
        leafConstructor.setAccessible(true);
        var farLeaf = (DensityFunction)leafConstructor.newInstance(farY, source, source.minValue(), source.maxValue(), 1, 1, true);
        assertNull(LogicalNoise.quartClimateYOffset(farLeaf, farY), "symbolic Y is never narrowed to create a native cache");

        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE).movedPages(16));
        DensityFunction checked = new DensityFunction.Base() {
            @Override public double sample(NoisePos pos) {
                if (!context.canonicalY()) GenerationProjection.sampleYFromCheckedOffset(context.yOffset(), pos.blockY());
                return pos.blockX() + pos.blockZ();
            }
            @Override public double minValue() { return -1e9; }
            @Override public double maxValue() { return 1e9; }
            @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException(); }
        };
        var cached = new GenerationQuartCache.Points(checked, DensityFunctionTypes.constant(123), context, context.yOffset());
        assertThrows(IllegalArgumentException.class, () -> cached.sample(new DensityFunction.UnblendedNoisePos(0, 1, 0)));
        context.withCanonicalY(() -> {
            assertEquals(0, cached.sample(new DensityFunction.UnblendedNoisePos(0, 1, 0)), "canonical-safe points outside the physical chart fall back"); return null;
        });
        assertEquals(4, cached.sample(new DensityFunction.UnblendedNoisePos(1, 0, 3)), "nonquart points never use rounded cache values");
        assertNull(GenerationContext.current());
    }

    private static LogicalChunkGenerator generator(String profile) {
        if (!profile.equals("amplified")) return DimensionGenerationProfileTest.generator(profile);
        var sampling = new WorldgenSampling(0x71ca1L);
        var generator = new LogicalChunkGenerator(sampling.biomes, sampling.lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                .getOrThrow(ChunkGeneratorSettings.AMPLIFIED), new Identifier(WorldgenSampling.SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        return generator;
    }
    private static ChunkGeneratorSettings shifted(ChunkGeneratorSettings s, int offset) {
        var shape = s.generationShapeConfig();
        return new ChunkGeneratorSettings(new GenerationShapeConfig(shape.minimumY() - offset, shape.height(), shape.horizontalSize(), shape.verticalSize()),
                s.defaultBlock(), s.defaultFluid(), s.noiseRouter(), s.surfaceRule(), s.spawnTarget(), s.seaLevel() - offset,
                s.mobGenerationDisabled(), s.hasAquifers(), s.oreVeins(), s.usesLegacyRandom());
    }
    private static ChunkNoiseSampler sampler(NoiseConfig noise, ChunkGeneratorSettings settings, int x, int z) {
        DensityFunctionTypes.Beardifying beard = new DensityFunctionTypes.Beardifying() {
            @Override public double sample(NoisePos pos) { return 0; }
            @Override public double minValue() { return 0; }
            @Override public double maxValue() { return 0; }
        };
        var fluid = new AquiferSampler.FluidLevel(settings.seaLevel(), settings.defaultFluid());
        return new ChunkNoiseSampler(4, noise, x, z, settings.generationShapeConfig(), beard, settings, (a,b,c) -> fluid, Blender.getNoBlending());
    }
    private static MultiNoiseUtil.MultiNoiseSampler originalClimate(ChunkNoiseSampler sampler, NoiseConfig noise, ChunkGeneratorSettings settings) {
        var router = noise.getNoiseRouter(); var fields = new DensityFunction[]{router.temperature(), router.vegetation(), router.continents(), router.erosion(), router.depth(), router.ridges()};
        Method method;
        try { method = ChunkNoiseSampler.class.getDeclaredMethod("getActualDensityFunction", DensityFunction.class); method.setAccessible(true); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        for (int i = 0; i < fields.length; i++) fields[i] = fields[i].apply(function -> (DensityFunction)invoke(method, sampler, function));
        return new MultiNoiseUtil.MultiNoiseSampler(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], settings.spawnTarget());
    }
    private static MultiNoiseUtil.MultiNoiseSampler nativeClimate(ChunkNoiseSampler sampler, NoiseConfig noise, ChunkGeneratorSettings settings) {
        try {
            Method method = ChunkNoiseSampler.class.getDeclaredMethod("createMultiNoiseSampler", NoiseRouter.class, List.class); method.setAccessible(true);
            return (MultiNoiseUtil.MultiNoiseSampler)invoke(method, sampler, noise.getNoiseRouter(), settings.spawnTarget());
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static Object invoke(Method method, Object receiver, Object... args) {
        try { return method.invoke(receiver, args); }
        catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new AssertionError(failure.getCause());
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static DensityFunction[] fields(MultiNoiseUtil.MultiNoiseSampler sampler) {
        return new DensityFunction[]{sampler.temperature(), sampler.humidity(), sampler.continentalness(), sampler.erosion(), sampler.depth(), sampler.weirdness()};
    }
    @SuppressWarnings("unchecked") private static ThreadLocal<RawOffsetSamples.WorkerCache> worker() throws Exception {
        var field = RawOffsetSamples.class.getDeclaredField("WORKER"); field.setAccessible(true); return (ThreadLocal<RawOffsetSamples.WorkerCache>)field.get(null);
    }
    private static void assertBits(double expected, double observed) { assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(observed)); }
}
