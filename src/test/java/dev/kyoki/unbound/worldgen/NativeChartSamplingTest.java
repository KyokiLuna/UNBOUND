package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseParametersKeys;
import net.minecraft.world.gen.noise.NoiseRouter;
import org.junit.jupiter.api.Test;

class NativeChartSamplingTest {
    @Test void nativeDensitySamplersKeepRawCoordinatesWhileBoundSurfaceSamplersStillMapLogicalCharts() throws Exception {
        var sampling = new WorldgenSampling(0x4348415254L);
        var tile = sampling.logical.tile(sampling.seed);
        assertTrue(tile.nativeChart());
        var density = tile.config().getOrCreateSampler(NoiseParametersKeys.TEMPERATURE);
        var rawSurface = tile.config().getOrCreateSampler(NoiseParametersKeys.SURFACE);
        assertTrue(((LogicalSampler)density).unbound$isNativeChart());
        assertFalse(((LogicalSampler)rawSurface).unbound$isNativeChart(), "surface-only samplers are not density chart samplers");
        var huge = ExactInteger.parse("2^(10^100)");
        var frame = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge, huge.negate()), ExactInteger.ZERO);
        var context = sampling.logical.context(frame);
        var bound = sampling.logical.noise(context);
        var surface = bound.getOrCreateSampler(NoiseParametersKeys.SURFACE);
        assertNotSame(rawSurface, surface);
        assertFalse(((LogicalSampler)surface).unbound$isNativeChart());
        assertFalse(((LogicalSampler)bound.getOrCreateSampler(NoiseParametersKeys.TEMPERATURE)).unbound$isNativeChart());
        for (int[] point : new int[][]{{-2049, -2048}, {-1, 0}, {0, 0}, {2048, 2048}, {12344, 54320}}) {
            double nativeValue = GenerationContext.raw(() -> density.sample(point[0] * .25, 0, point[1] * .25));
            assertBits(nativeValue, context.call(() -> density.sample(point[0] * .25, 0, point[1] * .25)));
            double expectedSurface = 0;
            for (var chart : context.address().samples(point[0], point[1]))
                expectedSurface += chart.weight() * GenerationContext.raw(() -> rawSurface.sample(chart.noiseX(), 17, chart.noiseZ()));
            assertBits(expectedSurface, context.call(() -> surface.sample(point[0], 17, point[1])));
            assertNull(GenerationContext.current());
        }
        var local = worker(); var previous = local.get(); var misses = new AtomicInteger();
        local.set(new RawOffsetSamples.WorkerCache(32 << 10, (noise, x, y, z) -> {
            assertSame(context, GenerationContext.current(), "the actual verified production leaf retains CURRENT through native sampling");
            misses.incrementAndGet(); return noise.noise().sample(x, y, z);
        }));
        try {
            context.call(() -> bound.getNoiseRouter().temperature().sample(new DensityFunction.UnblendedNoisePos(7, 64, 9)));
            assertTrue(misses.get() > 0, "the real native sampler must execute rather than pass solely through old memo hits");
            assertNull(GenerationContext.current());
        } finally { local.set(previous); }
    }

    @Test void nativeLeafTrustKeepsEveryOldBitAndSixFieldIdentityAcrossProfilesFramesAndCorners() throws Exception {
        Set<Class<?>> types = Set.of(DensityFunctionTypes.Noise.class, DensityFunctionTypes.ShiftedNoise.class,
                DensityFunctionTypes.ShiftA.class, DensityFunctionTypes.ShiftB.class, DensityFunctionTypes.Shift.class,
                DensityFunctionTypes.WeirdScaledSampler.class, net.minecraft.util.math.noise.InterpolatedNoiseSampler.class,
                DensityFunctionTypes.EndIslands.class);
        var huge = ExactInteger.parse("2^(10^100)");
        for (String profile : new String[]{"overworld", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(profile);
            var tile = generator.tile(generator.worldSeed());
            assertTrue(tile.nativeChart(), profile + " native graph is completely verified");
            Map<Class<?>, DensityFunction> sources = new LinkedHashMap<>();
            for (var node : tile.nodes()) if (types.contains(node.getClass()))
                sources.putIfAbsent(node.getClass(), node);
            assertFalse(sources.isEmpty(), "the sampling regression must execute real density leaves for " + profile);
            var space = new SpaceId(generator.logicalDimension().toString());
            var far = new SimulationOrigin(space, huge.negate(), huge);
            for (var frame : new FrameState[]{FrameState.zero(space), new FrameState(far, ExactInteger.ZERO).movedPages(-3),
                    new FrameState(far, ExactInteger.ZERO).movedPages(1)}) {
                var context = generator.context(frame);
                for (var source : sources.values()) for (int[] units : new int[][]{{1, 1}, {16, 40}, {64, 40}}) {
                    var conservative = leaf(context, source, units[0], units[1], false);
                    var trusted = leaf(context, source, units[0], units[1], tile.nativeChart());
                    assertEquals(conservative, trusted, "derived chart trust never enters the six-field native cache identity");
                    assertEquals(conservative.hashCode(), trusted.hashCode());
                    for (int[] point : new int[][]{{-2049, -2048}, {-2048, -2049}, {-1, 0}, {0, 0}, {2048, 2048}, {12344, 54320}}) {
                        var pos = new DensityFunction.UnblendedNoisePos(Math.floorDiv(point[0], units[0]), Math.floorDiv(-37, units[1]),
                                Math.floorDiv(point[1], units[0]));
                        context.call(() -> {
                            assertBits(conservative.sample(pos), trusted.sample(pos));
                            context.withCanonicalY(() -> { assertBits(conservative.sample(pos), trusted.sample(pos)); return null; });
                            assertSame(context, GenerationContext.current());
                            return null;
                        });
                        assertNull(GenerationContext.current());
                    }
                }
            }
        }
    }

    @Test void unrelatedModNodeWithTheSameSimpleNameRetainsItsOwnField() {
        record EndIslands(double level) implements DensityFunction.Base {
            @Override public double sample(NoisePos pos) { return level; }
            @Override public double minValue() { return level; }
            @Override public double maxValue() { return level; }
            @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException(); }
        }
        var sampling = new WorldgenSampling(71);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var custom = new EndIslands(0.125);
        var bound = LogicalNoise.bind(customTemperature(sampling, custom), context);
        assertSame(custom, bound.getNoiseRouter().temperature());
        assertBits(0.125, bound.getMultiNoiseSampler().temperature().sample(new DensityFunction.UnblendedNoisePos(7, 64, 9)));
    }

    @Test void unknownChildKeepsGenericRawScopeAndLeavesItsSamplerUnmarked() throws Exception {
        var sampling = new WorldgenSampling(71);
        var calls = new AtomicInteger();
        DensityFunction unknown = new DensityFunction.Base() {
            @Override public double sample(NoisePos pos) {
                assertNull(GenerationContext.current(), "unknown children retain the old raw scope");
                calls.incrementAndGet(); return .125;
            }
            @Override public double minValue() { return .125; }
            @Override public double maxValue() { return .125; }
            @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException(); }
        };
        var customSpline = new net.minecraft.util.math.Spline<DensityFunctionTypes.Spline.SplinePos, DensityFunctionTypes.Spline.DensityFunctionWrapper>() {
            @Override public float apply(DensityFunctionTypes.Spline.SplinePos pos) {
                assertNull(GenerationContext.current(), "unknown math-spline children also retain the raw scope");
                calls.incrementAndGet(); return .125f;
            }
            @Override public float min() { return .125f; }
            @Override public float max() { return .125f; }
            @Override public String getDebugString() { return "unknown child fixture"; }
            @Override public net.minecraft.util.math.Spline<DensityFunctionTypes.Spline.SplinePos, DensityFunctionTypes.Spline.DensityFunctionWrapper>
                    apply(net.minecraft.util.math.Spline.Visitor<DensityFunctionTypes.Spline.DensityFunctionWrapper> visitor) { return this; }
        };
        for (var input : new DensityFunction[]{unknown, DensityFunctionTypes.spline(customSpline)}) {
            var parameters = sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS).getOrThrow(NoiseParametersKeys.TEMPERATURE);
            var shifted = DensityFunctionTypes.shiftedNoise(input, DensityFunctionTypes.zero(), .25, parameters);
            var config = customTemperature(sampling, shifted); var tile = LogicalNoise.tile(config);
            assertFalse(tile.nativeChart());
            assertFalse(((LogicalSampler)config.getOrCreateSampler(NoiseParametersKeys.TEMPERATURE)).unbound$isNativeChart());
            var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
            var field = leaf(context, config.getNoiseRouter().temperature(), 1, 1, tile.nativeChart());
            var pos = new DensityFunction.UnblendedNoisePos(-1, 64, 0);
            context.call(() -> { assertTrue(Double.isFinite(field.sample(pos))); assertSame(context, GenerationContext.current()); return null; });
        }
        assertTrue(calls.get() > 0);
        assertNull(GenerationContext.current());
    }

    @Test void trustedAndGenericNestedScopesRestoreTheirOwnMemoAndCurrentAfterFailures() throws Exception {
        var sampling = new WorldgenSampling(71);
        var a = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var b = sampling.logical.context(a.frame().movedPages(1));
        var local = worker(); var previous = local.get();
        var cache = new RawOffsetSamples.WorkerCache(32 << 10, (noise, x, y, z) -> noise.noise().sample(x, y, z));
        local.set(cache);
        try {
            a.call(() -> RawOffsetSamples.blendNativeChart(a, 0, 64, 0, (x, y, z) -> {
                assertSame(a, GenerationContext.current());
                b.call(() -> RawOffsetSamples.blendNativeChart(b, 0, 64, 0, (bx, by, bz) -> {
                    assertSame(b, GenerationContext.current()); return 1;
                }));
                assertSame(a, GenerationContext.current());
                assertThrows(IllegalStateException.class, () -> RawOffsetSamples.blend(b, 0, 64, 0, (bx, by, bz) -> {
                    assertNull(GenerationContext.current()); throw new IllegalStateException("generic scope fixture");
                }));
                assertSame(a, GenerationContext.current());
                return 1;
            }));
            assertNull(GenerationContext.current());
            assertThrows(IllegalStateException.class, () -> a.call(() -> RawOffsetSamples.blendNativeChart(a, 0, 64, 0, (x, y, z) -> {
                assertSame(a, GenerationContext.current()); throw new IllegalStateException("native chart fixture");
            })));
            assertNull(GenerationContext.current());
            var active = RawOffsetSamples.WorkerCache.class.getDeclaredField("active"); active.setAccessible(true);
            assertNull(active.get(cache), "both blend paths release their native memo scope on success and failure");
            assertTrue(cache.retainedBytes() <= 32 << 10);
        } finally { local.set(previous); }
    }

    private static DensityFunction leaf(GenerationContext context, DensityFunction source, int xz, int y, boolean nativeChart) throws Exception {
        var constructor = Class.forName(LogicalNoise.class.getName() + "$Leaf").getDeclaredConstructor(GenerationContext.class,
                DensityFunction.class, double.class, double.class, int.class, int.class, boolean.class);
        constructor.setAccessible(true);
        return (DensityFunction)constructor.newInstance(context, source, source.minValue(), source.maxValue(), xz, y, nativeChart);
    }
    private static NoiseConfig customTemperature(WorldgenSampling sampling, DensityFunction temperature) {
        var original = sampling.settings.value(); var router = original.noiseRouter();
        var custom = new NoiseRouter(router.barrierNoise(), router.fluidLevelFloodednessNoise(), router.fluidLevelSpreadNoise(), router.lavaNoise(),
                temperature, router.vegetation(), router.continents(), router.erosion(), router.depth(), router.ridges(),
                router.initialDensityWithoutJaggedness(), router.finalDensity(), router.veinToggle(), router.veinRidged(), router.veinGap());
        var settings = new ChunkGeneratorSettings(original.generationShapeConfig(), original.defaultBlock(), original.defaultFluid(),
                custom, original.surfaceRule(), original.spawnTarget(), original.seaLevel(), original.mobGenerationDisabled(),
                original.hasAquifers(), original.oreVeins(), original.usesLegacyRandom());
        return NoiseConfig.create(settings, sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
    }
    private static void assertBits(double expected, double actual) { assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual)); }
    @SuppressWarnings("unchecked") private static ThreadLocal<RawOffsetSamples.WorkerCache> worker() throws Exception {
        var field = RawOffsetSamples.class.getDeclaredField("WORKER"); field.setAccessible(true);
        return (ThreadLocal<RawOffsetSamples.WorkerCache>)field.get(null);
    }
}
