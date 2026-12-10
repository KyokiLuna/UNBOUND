package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseParametersKeys;
import org.junit.jupiter.api.Test;

class RawOffsetSamplesTest {
    @Test void installedNativeOffsetHooksReuseExactTranslatedSamplesOnlyInsideRawLeafScope() throws Exception {
        var sampling = new WorldgenSampling(71);
        var source = noise(sampling);
        var parameter = sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS).getOrThrow(NoiseParametersKeys.OFFSET);
        DensityFunction[] offsets = {DensityFunctionTypes.shiftA(parameter), DensityFunctionTypes.shiftB(parameter), DensityFunctionTypes.shift(parameter)};
        for (int i = 0; i < offsets.length; i++) offsets[i] = offsets[i].apply(new DensityFunction.DensityFunctionVisitor() {
            @Override public DensityFunction apply(DensityFunction function) { return function; }
            @Override public DensityFunction.Noise apply(DensityFunction.Noise ignored) { return source; }
        });
        var calls = new AtomicInteger();
        var cache = new RawOffsetSamples.WorkerCache(32 << 10, (noise, x, y, z) -> {
            calls.incrementAndGet(); return uncached(noise, x, y, z);
        });
        var worker = worker(); var previous = worker.get(); worker.set(cache);
        try {
            var huge = ExactInteger.parse("2^(10^100)");
            var symbolic = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), huge.negate()).movedPages(-3);
            for (var frame : new FrameState[]{FrameState.zero(WorldgenSampling.SPACE), symbolic}) {
                var context = sampling.logical.context(frame);
                for (int[] point : new int[][]{{-2049,-37,-2049},{-2048,0,0},{-1,-1,0},{0,17,0},{17,70,-31},{2048,-37,2048}}) {
                    for (int kind = 0; kind < offsets.length; kind++) {
                        final int type = kind; DensityFunction offset = offsets[kind];
                        double expected = 0;
                        for (var chart : context.address().samples(point[0], point[2]))
                            expected += chart.weight() * reference(source, type, chart.noiseX(), point[1], chart.noiseZ());
                        double actual = context.call(() -> {
                            double value = RawOffsetSamples.blend(context, point[0], point[1], point[2], (x, y, z) -> {
                                assertNull(GenerationContext.current());
                                var pos = new DensityFunction.UnblendedNoisePos(x, y, z);
                                double first = offset.sample(pos); int afterFirst = calls.get();
                                assertBits(reference(source, type, x, y, z), first);
                                assertBits(first, offset.sample(pos));
                                assertEquals(afterFirst, calls.get(), "installed native redirect must hit the same raw point");
                                return first;
                            });
                            assertSame(context, GenerationContext.current());
                            return value;
                        });
                        assertBits(expected, actual);
                    }
                }
            }
            assertTrue(calls.get() > 0, "the installed native redirects must actually enter the memo");
            int outside = calls.get();
            for (int i = 0; i < offsets.length; i++) {
                var pos = new DensityFunction.UnblendedNoisePos(3, -7, 11);
                double expected = reference(source, i, 3, -7, 11);
                assertBits(expected, offsets[i].sample(pos)); assertBits(expected, offsets[i].sample(pos));
            }
            assertEquals(outside, calls.get(), "outside a leaf scope native evaluation bypasses the memo and its miss callback");
        } finally { worker.set(previous); }
        assertNull(GenerationContext.current());
    }

    @Test void installedNativeNoiseHookReusesScaledClimateAndCaveSamplesInsideOpaqueLeaves() throws Exception {
        var sampling = new WorldgenSampling(71);
        var temperature = sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS).getOrThrow(NoiseParametersKeys.TEMPERATURE);
        var source = new DensityFunction.Noise(temperature, sampling.vanillaNoise.getOrCreateSampler(NoiseParametersKeys.TEMPERATURE));
        var nodes = new DensityFunction[]{
                DensityFunctionTypes.shiftedNoise(DensityFunctionTypes.constant(.125), DensityFunctionTypes.constant(-.75), .25, temperature),
                DensityFunctionTypes.noise(temperature, .75, .5)};
        for (int i = 0; i < nodes.length; i++) nodes[i] = nodes[i].apply(new DensityFunction.DensityFunctionVisitor() {
            @Override public DensityFunction apply(DensityFunction function) { return function; }
            @Override public DensityFunction.Noise apply(DensityFunction.Noise ignored) { return source; }
        });
        var calls = new AtomicInteger();
        var cache = new RawOffsetSamples.WorkerCache(32 << 10, (noise, x, y, z) -> {
            calls.incrementAndGet(); return uncached(noise, x, y, z);
        });
        var worker = worker(); var previous = worker.get(); worker.set(cache);
        try {
            var huge = ExactInteger.parse("2^(10^100)");
            var symbolic = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), ExactInteger.ZERO).movedPages(3);
            for (var frame : new FrameState[]{FrameState.zero(WorldgenSampling.SPACE), symbolic}) {
                var context = sampling.logical.context(frame);
                for (int[] point : new int[][]{{-2049,-37,-2049},{-2048,0,0},{-1,-1,0},{0,17,0},{17,70,-31},{2048,-37,2048}}) {
                    for (int kind = 0; kind < nodes.length; kind++) {
                        final int type = kind; DensityFunction node = nodes[kind];
                        double expected = 0;
                        for (var chart : context.address().samples(point[0], point[2]))
                            expected += chart.weight() * scaledReference(source, type, chart.noiseX(), point[1], chart.noiseZ());
                        double actual = context.call(() -> RawOffsetSamples.blend(context, point[0], point[1], point[2], (x, y, z) -> {
                            assertNull(GenerationContext.current());
                            var pos = new DensityFunction.UnblendedNoisePos(x, y, z);
                            double first = node.sample(pos); int afterFirst = calls.get();
                            assertBits(scaledReference(source, type, x, y, z), first);
                            assertBits(first, node.sample(pos));
                            assertEquals(afterFirst, calls.get(), "all native density noises must reuse exact raw inputs");
                            if (type == 0) {
                                assertBits(first, node.sample(new DensityFunction.UnblendedNoisePos(x, y + 19, z)));
                                assertEquals(afterFirst, calls.get(), "native zero-Y scaling must share the same climate sample across heights");
                            }
                            return first;
                        }));
                        assertBits(expected, actual);
                    }
                }
            }
            assertTrue(calls.get() > 0, "non-offset nodes must actually enter the installed native hook");
            int outside = calls.get();
            for (var node : nodes) {
                var pos = new DensityFunction.UnblendedNoisePos(3, -7, 11);
                double first = node.sample(pos); assertBits(first, node.sample(pos));
            }
            assertEquals(outside, calls.get(), "outside a raw leaf native noise bypasses the memo and its miss callback");
            assertEquals(0.0, new DensityFunction.Noise(temperature).sample(1, 2, 3));
            assertEquals(outside, calls.get(), "uninitialized native noise retains its zero fallback");
        } finally { worker.set(previous); }
        assertNull(GenerationContext.current());
    }

    @Test void collisionsSourceIdentityAndNestedOwnersNeverReturnAnotherExactSample() {
        var sampling = new WorldgenSampling(71); var changed = new WorldgenSampling(72);
        var first = noise(sampling); var second = noise(changed);
        var a = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var b = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE).movedPages(-1));
        var calls = new AtomicInteger();
        var memo = new RawOffsetSamples.WorkerCache(553, (noise, x, y, z) -> { calls.incrementAndGet(); return noise.sample(x,y,z); });
        for (var context : new GenerationContext[]{a, b, a}) {
            var previous = memo.enter(context);
            try {
                for (var source : new DensityFunction.Noise[]{first, second, first}) {
                    for (double[] xyz : new double[][]{{-17.25,0,31.5},{-17,0,31.5},{-17,-.25,31.5},{-17,-.25,31.75},{-0.0,0,0},{0,0,0}}) {
                        int before = calls.get();
                        double expected = source.sample(xyz[0],xyz[1],xyz[2]);
                        assertBits(expected, memo.sample(source,xyz[0],xyz[1],xyz[2]));
                        assertBits(expected, memo.sample(source,xyz[0],xyz[1],xyz[2]));
                        assertEquals(before + 1, calls.get(), "one slot forces full-key collision fallback, including signed zero");
                    }
                }
            } finally { memo.leave(previous); }
        }
        var outer = memo.enter(a);
        try {
            assertBits(first.sample(1,2,3), memo.sample(first,1,2,3));
            var nested = memo.enter(b);
            try { assertBits(second.sample(1,2,3), memo.sample(second,1,2,3)); throw new IllegalStateException("scope fixture"); }
            catch (IllegalStateException expected) { assertEquals("scope fixture", expected.getMessage()); }
            finally { memo.leave(nested); }
            int before = calls.get();
            assertBits(first.sample(1,2,3), memo.sample(first,1,2,3));
            assertBits(first.sample(1,2,3), memo.sample(first,1,2,3));
            assertEquals(before + 1, calls.get(), "the restored outer owner must revalidate its own cache");
        } finally { memo.leave(outer); }
        int inactive = calls.get();
        double expected = uncached(first, 1, 2, 3);
        assertBits(expected, memo.sample(first, 1, 2, 3));
        assertBits(expected, memo.sample(first, 1, 2, 3));
        assertEquals(inactive + 2, calls.get(), "the directly used inactive memo still evaluates its native delegate each time");
        assertEquals(553, memo.retainedBytes());
    }

    @Test void memoIsByteBoundedWorkerConfinedAndDoesNotStronglyRetainItsContext() throws Exception {
        var sampling = new WorldgenSampling(71); var source = noise(sampling);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var memo = new RawOffsetSamples.WorkerCache(32 << 10, DensityFunction.Noise::sample);
        int retained = memo.retainedBytes(); assertTrue(retained <= 32 << 10);
        var previous = memo.enter(context);
        try {
            for (int i = 0; i < 4096; i++) {
                double x = i * 17.25 - 32_768, y = i * -.25, z = i * 29.5 + 65_536;
                assertBits(source.sample(x,y,z), memo.sample(source,x,y,z));
            }
            assertEquals(retained, memo.retainedBytes());
            CompletableFuture.runAsync(() -> {
                assertThrows(IllegalStateException.class, () -> memo.sample(source,1,2,3));
                assertThrows(IllegalStateException.class, () -> memo.enter(context));
            }).get(5, TimeUnit.SECONDS);
            var field = RawOffsetSamples.WorkerCache.class.getDeclaredField("owner"); field.setAccessible(true);
            var owner = assertInstanceOf(WeakReference.class, field.get(memo));
            assertSame(context, owner.get()); owner.clear();
            assertBits(source.sample(1,2,3), memo.sample(source,1,2,3));
        } finally { memo.leave(previous); }
        assertThrows(IllegalArgumentException.class, () -> new RawOffsetSamples.WorkerCache(552, DensityFunction.Noise::sample));
    }

    @Test void wholeNativeInterpolatedSamplesKeepNativeBitsAndReuseActualRepeatedColumnPoints() throws Exception {
        var sampling = new WorldgenSampling(71);
        var source = interpolated(sampling); var calls = new AtomicInteger();
        GenerationAtlas.Noise3D reference = (x, y, z) -> source.sample(new DensityFunction.UnblendedNoisePos(x, y, z));
        GenerationAtlas.Noise3D counted = (x, y, z) -> { calls.incrementAndGet(); return reference.sample(x, y, z); };
        var cache = new RawOffsetSamples.WorkerCache(32 << 10, RawOffsetSamplesTest::uncached);
        var worker = worker(); var previous = worker.get(); worker.set(cache);
        try {
            var huge = ExactInteger.parse("2^(10^100)");
            var symbolic = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), ExactInteger.ZERO).movedPages(1);
            for (var frame : new FrameState[]{FrameState.zero(WorldgenSampling.SPACE), symbolic}) {
                var context = sampling.logical.context(frame);
                context.run(() -> {
                    for (int[] point : new int[][]{{-2049,-63,-2049},{-2048,0,0},{-1,-1,0},{0,17,0},{17,70,-31},{2048,319,2048}}) {
                        double expected = context.address().blend(point[0], point[1], point[2], reference);
                        assertBits(expected, RawOffsetSamples.blendNativeInterpolated(context, source, point[0], point[1], point[2], counted));
                        int first = calls.get();
                        assertBits(expected, RawOffsetSamples.blendNativeInterpolated(context, source, point[0], point[1], point[2], counted));
                        assertEquals(first, calls.get(), "same completed blended native kernel must not run twice");
                        assertSame(context, GenerationContext.current());
                    }
                    // Native RangeChoice.fill first fills its input column and then samples the selected
                    // branch at those same positions. Replay that point order without native graph changes.
                    var values = new double[49]; int before = calls.get();
                    for (int i = 0; i < values.length; i++) {
                        int y = -64 + 8 * i;
                        values[i] = RawOffsetSamples.blendNativeInterpolated(context, source, 13, y, -29, counted);
                        assertBits(context.address().blend(13, y, -29, reference), values[i]);
                    }
                    int firstPass = calls.get() - before; before = calls.get();
                    for (int i = 0; i < values.length; i++)
                        assertBits(values[i], RawOffsetSamples.blendNativeInterpolated(context, source, 13, -64 + 8 * i, -29, counted));
                    assertTrue(calls.get() - before < firstPass, "the unchanged byte-bounded table must reuse real repeated column samples");
                });
            }
            assertTrue(cache.retainedBytes() <= 32 << 10);
            var a = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
            var b = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE).moved(java.math.BigInteger.ONE, java.math.BigInteger.ZERO, java.math.BigInteger.ZERO));
            a.run(() -> {
                double expected = a.address().blend(29, 31, 37, reference);
                double nestedExpected = b.address().blend(29, 31, 37, reference);
                assertNotEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(nestedExpected));
                assertBits(expected, RawOffsetSamples.blendNativeInterpolated(a, source, 29, 31, 37, (x,y,z) -> {
                    b.run(() -> assertBits(nestedExpected, RawOffsetSamples.blendNativeInterpolated(b, source, 29, 31, 37, counted)));
                    return reference.sample(x,y,z);
                }));
                // Enter B immediately, before another A read can accidentally hide a poisoned owner.
                b.run(() -> assertBits(nestedExpected, RawOffsetSamples.blendNativeInterpolated(b, source, 29, 31, 37, counted)));
                assertBits(expected, RawOffsetSamples.blendNativeInterpolated(a, source, 29, 31, 37, counted));
                int first = calls.get();
                assertBits(expected, RawOffsetSamples.blendNativeInterpolated(a, source, 29, 31, 37, counted));
                assertEquals(first, calls.get(), "nested owner selection must restore the exact outer result");
                var failure = new IllegalStateException("whole native leaf failure");
                assertSame(failure, assertThrows(IllegalStateException.class, () -> RawOffsetSamples.blendNativeInterpolated(a, source, 61, 67, 71,
                        (x,y,z) -> { throw failure; })));
                assertSame(a, GenerationContext.current());
            });
        } finally { worker.set(previous); }
        assertNull(GenerationContext.current());
    }

    @Test void installedWholeLeafMemoRetainsCheckedYScopesNativeSourceIdentityAndUnknownFallbacks() throws Exception {
        var sampling = new WorldgenSampling(71); var source = interpolated(sampling);
        var cache = new RawOffsetSamples.WorkerCache(553, RawOffsetSamplesTest::uncached);
        var worker = worker(); var previous = worker.get(); worker.set(cache);
        try {
            var frame = FrameState.zero(WorldgenSampling.SPACE).movedPages(1);
            var context = sampling.logical.context(frame);
            var checked = leaf(context, source, 1, 1, true); var original = leaf(context, source, 1, 1, false);
            var point = new DensityFunction.UnblendedNoisePos(13, 37, -29);
            for (boolean canonical : new boolean[]{false, true, false}) context.run(() -> {
                java.util.function.Supplier<Double> compare = () -> {
                    double expected = original.sample(point); assertBits(expected, checked.sample(point));
                    assertBits(expected, checked.sample(point)); return expected;
                };
                if (canonical) context.withCanonicalY(compare); else context.withPhysicalY(compare);
            });
            var keysField = RawOffsetSamples.WorkerCache.class.getDeclaredField("keys"); keysField.setAccessible(true);
            assertSame(source, ((Object[])keysField.get(cache))[0], "installed Leaf memo retains only the pure native kernel, never its Leaf/context/world");
            var noise = noise(sampling);
            context.run(() -> RawOffsetSamples.blendNativeChart(context, 0, 0, 0, (x,y,z) -> {
                assertBits(uncached(noise, 13, 37, -29), cache.sample(noise, 13, 37, -29)); return 0;
            }));
            context.run(() -> assertBits(original.sample(point), checked.sample(point)));
            var huge = ExactInteger.parse("2^(10^100)");
            var distant = sampling.logical.context(new FrameState(frame.origin(), huge));
            var distantLeaf = leaf(distant, source, 1, 1, true);
            distant.run(() -> {
                distant.withCanonicalY(() -> distantLeaf.sample(point));
                assertThrows(IllegalArgumentException.class, () -> distant.withPhysicalY(() -> distantLeaf.sample(point)),
                        "cached canonical point cannot conceal an invalid physical source-Y projection");
            });
            var scaledContext = sampling.logical.context(distant.frame().movedPages(1));
            var scaled = leaf(scaledContext, source, 2, 1, true);
            scaledContext.run(() -> scaledContext.withCanonicalY(() -> scaled.sample(point)));
            assertNull(((Object[])keysField.get(cache))[0], "non-unit leaf keeps its original uncached whole-value path");
            var unknownCalls = new AtomicInteger();
            var unknown = new InterpolatedNoiseSampler(Random.create(19), .25, .125, 80, 160, 8) {
                @Override public double sample(DensityFunction.NoisePos pos) {
                    unknownCalls.incrementAndGet(); assertNull(GenerationContext.current()); return super.sample(pos);
                }
            };
            var generic = leaf(context, unknown, 1, 1, false);
            context.run(() -> { generic.sample(point); int first = unknownCalls.get(); generic.sample(point); assertEquals(first * 2, unknownCalls.get()); });
            sampling.logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 72);
            var refreshed = sampling.logical.context(frame);
            for (var active : new GenerationContext[]{refreshed, context, refreshed})
                active.run(() -> assertBits(original.sample(point), checked.sample(point)));
            assertEquals(553, cache.retainedBytes());
        } finally { worker.set(previous); }
        assertNull(GenerationContext.current());
    }

    @Test void adjacentNativeWorkersReuseOnlyExactSignedSeamRows() throws Exception {
        var sampling = new WorldgenSampling(71);
        var source = interpolated(sampling);
        var shape = sampling.settings.value().generationShapeConfig();
        var huge = ExactInteger.parse("2^(10^100)");
        var frame = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), ExactInteger.ZERO);
        var context = sampling.logical.context(frame);
        var foreign = sampling.logical.context(frame.moved(java.math.BigInteger.ONE, java.math.BigInteger.ZERO, java.math.BigInteger.ZERO));
        var shared = NativeBoundaryNoise.create(context, shape);
        assertNotNull(shared);
        assertTrue(shared.maximumRetainedBytes() <= NativeBoundaryNoise.BYTE_BUDGET);
        assertTrue(context.address().samples(0, -4).size() > 1, "fixture must cross an actual atlas seam");

        GenerationAtlas.Noise3D reference = (x, y, z) -> source.sample(new DensityFunction.UnblendedNoisePos(x, y, z));
        var calls = new AtomicInteger();
        GenerationAtlas.Noise3D counted = (x, y, z) -> {
            calls.incrementAndGet();
            return reference.sample(x, y, z);
        };

        var west = Executors.newSingleThreadExecutor();
        var east = Executors.newSingleThreadExecutor();
        try {
            var firstWorker = west.submit(() -> context.call(() -> {
                RawOffsetSamples.onBoundary(shared.scope(new ChunkPos(-1, -1)), () -> {
                    for (int y = -64; y <= 320; y += 8)
                        assertBits(context.address().blend(0, y, -4, reference),
                                RawOffsetSamples.blendNativeInterpolated(context, source, 0, y, -4, counted));
                    return null;
                });
                RawOffsetSamples.onBoundary(shared.scope(new ChunkPos(0, -1)), () -> {
                    for (int[] point : new int[][]{{4, 0, -4}, {0, 0, -3}, {0, 1, -4}})
                        assertBits(context.address().blend(point[0], point[1], point[2], reference),
                                RawOffsetSamples.blendNativeInterpolated(context, source, point[0], point[1], point[2], counted));
                    return null;
                });
                return Thread.currentThread();
            })).get(5, TimeUnit.SECONDS);
            int afterWest = calls.get();
            assertTrue(afterWest > 0);

            east.submit(() -> context.call(() ->
                    RawOffsetSamples.onBoundary(shared.scope(new ChunkPos(0, -1)), () -> {
                        assertNotSame(firstWorker, Thread.currentThread());
                        for (int y = -64; y <= 320; y += 8)
                            assertBits(context.address().blend(0, y, -4, reference),
                                    RawOffsetSamples.blendNativeInterpolated(context, source, 0, y, -4, counted));
                        assertEquals(afterWest, calls.get(), "all second-worker seam samples use the completed shared values");

                        foreign.run(() -> assertBits(foreign.address().blend(0, 0, -4, reference),
                                RawOffsetSamples.blendNativeInterpolated(foreign, source, 0, 0, -4, counted)));
                        assertTrue(calls.get() > afterWest, "a different logical chart must evaluate its own sample");
                        int afterForeign = calls.get();
                        assertBits(context.address().blend(0, 0, -4, reference),
                                RawOffsetSamples.blendNativeInterpolated(context, source, 0, 0, -4, counted));
                        assertEquals(afterForeign, calls.get(), "the foreign lookup did not disturb the exact shared row");

                        for (int[] point : new int[][]{{4, 0, -4}, {0, 0, -3}, {0, 1, -4}}) {
                            int before = calls.get();
                            assertBits(context.address().blend(point[0], point[1], point[2], reference),
                                    RawOffsetSamples.blendNativeInterpolated(context, source, point[0], point[1], point[2], counted));
                            assertTrue(calls.get() > before, "interior or off-lattice points still use the native path");
                        }
                        return null;
                    }))).get(5, TimeUnit.SECONDS);
        } finally {
            west.shutdownNow();
            east.shutdownNow();
        }
    }

    private static InterpolatedNoiseSampler interpolated(WorldgenSampling sampling) {
        return sampling.logical.tile(sampling.seed).nodes().stream().filter(node -> node.getClass() == InterpolatedNoiseSampler.class)
                .map(InterpolatedNoiseSampler.class::cast).findFirst().orElseThrow();
    }

    private static DensityFunction leaf(GenerationContext context, DensityFunction source, int xzUnit, int yUnit, boolean nativeChart) throws Exception {
        var type = Class.forName("dev.kyoki.unbound.worldgen.LogicalNoise$Leaf");
        var constructor = type.getDeclaredConstructor(GenerationContext.class, DensityFunction.class, double.class, double.class, int.class, int.class, boolean.class);
        constructor.setAccessible(true);
        return (DensityFunction)constructor.newInstance(context, source, source.minValue(), source.maxValue(), xzUnit, yUnit, nativeChart);
    }

    private static DensityFunction.Noise noise(WorldgenSampling sampling) {
        var key = NoiseParametersKeys.OFFSET;
        return new DensityFunction.Noise(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS).getOrThrow(key),
                sampling.vanillaNoise.getOrCreateSampler(key));
    }

    private static double reference(DensityFunction.Noise noise, int type, int x, int y, int z) {
        return switch (type) {
            case 0 -> noise.sample(x * .25, 0.0 * .25, z * .25) * 4.0;
            case 1 -> noise.sample(z * .25, x * .25, 0.0 * .25) * 4.0;
            case 2 -> noise.sample(x * .25, y * .25, z * .25) * 4.0;
            default -> throw new AssertionError(type);
        };
    }

    private static double scaledReference(DensityFunction.Noise noise, int type, int x, int y, int z) {
        return type == 0 ? uncached(noise, x * .25 + .125, y * 0.0, z * .25 - .75)
                : uncached(noise, x * .75, y * .5, z * .75);
    }

    private static double uncached(DensityFunction.Noise noise, double x, double y, double z) {
        return noise.noise() == null ? 0.0 : noise.noise().sample(x, y, z);
    }

    private static void assertBits(double expected, double actual) { assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual)); }

    @SuppressWarnings("unchecked") private static ThreadLocal<RawOffsetSamples.WorkerCache> worker() throws Exception {
        var field = RawOffsetSamples.class.getDeclaredField("WORKER"); field.setAccessible(true);
        return (ThreadLocal<RawOffsetSamples.WorkerCache>)field.get(null);
    }
}
