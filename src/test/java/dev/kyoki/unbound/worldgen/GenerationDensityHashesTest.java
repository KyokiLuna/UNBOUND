package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.util.math.Spline;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;
import org.junit.jupiter.api.Test;

class GenerationDensityHashesTest {
    @Test void installedRecordHooksKeepNativeStructuralCacheReuseAndAvoidRepeatedChildHashes() throws Exception {
        var sampling = new WorldgenSampling(71);
        var router = sampling.vanillaNoise.getNoiseRouter();
        var memo = new GenerationDensityHashes.Memo(router);
        var source = new CountingSource(7); var equalSource = new CountingSource(7);
        var child = source.square();
        var first = DensityFunctionTypes.add(DensityFunctionTypes.constant(.5), child);
        var equal = DensityFunctionTypes.add(DensityFunctionTypes.constant(.5), equalSource.square());
        int expected = first.hashCode(); source.hashes = 0;
        var sampler = sampler(sampling, sampling.vanillaNoise);
        Method actual = ChunkNoiseSampler.class.getDeclaredMethod("getActualDensityFunction", DensityFunction.class);
        actual.setAccessible(true);
        memo.call(router, () -> {
            assertEquals(expected, first.hashCode()); assertEquals(expected, first.hashCode());
            assertSame(first, actual(actual, sampler, first));
            assertSame(first, actual(actual, sampler, equal), "distinct structurally equal keys must retain vanilla's actual cache entry");
            assertEquals(1, source.hashes); assertEquals(1, equalSource.hashes);
            for (int i = 0; i < 2000; i++) {
                var parent = DensityFunctionTypes.add(DensityFunctionTypes.constant(i + 2), child);
                int baseline = GenerationDensityHashes.unscoped(parent::hashCode);
                source.hashes--; // Exclude the independent, deliberately uncached native oracle.
                assertEquals(baseline, parent.hashCode(), "full memo/collisions must retain the exact native hash");
            }
            assertEquals(1, source.hashes, "fresh parents must reuse their already-hashed shared native UnaryOperation child");
            return null;
        });
        var cache = ChunkNoiseSampler.class.getDeclaredField("actualDensityFunctionCache"); cache.setAccessible(true);
        assertEquals(HashMap.class, cache.get(sampler).getClass(), "the native map implementation is unchanged");
        assertTrue(memo.retainedBytes() <= 12_800);

        var splineSource = new CountingSource(9);
        var coordinate = new DensityFunctionTypes.Spline.DensityFunctionWrapper(RegistryEntry.of(splineSource));
        var spline = Spline.<DensityFunctionTypes.Spline.SplinePos, DensityFunctionTypes.Spline.DensityFunctionWrapper>builder(coordinate)
                .add(-1, 0).add(1, 1).build();
        int splineHash = spline.hashCode(); splineSource.hashes = 0;
        new GenerationDensityHashes.Memo(router).call(router, () -> {
            for (int i = 0; i < 20; i++) assertEquals(splineHash, spline.hashCode());
            assertEquals(1, splineSource.hashes, "the installed native Spline.Implementation hook must also reuse its original hash");
            return null;
        });
        assertEquals(0, GenerationDensityHashes.cached(first), "binding scopes never escape");
    }

    @Test void discardedNativeKeysAndCapturedRoutersAreWeakAndClearedReferencesFallBackExactly() throws Exception {
        var sampling = new WorldgenSampling(73); var router = sampling.vanillaNoise.getNoiseRouter();
        var memo = new GenerationDensityHashes.Memo(router);
        var parent = DensityFunctionTypes.add(DensityFunctionTypes.constant(.5), new CountingSource(7).square());
        int expected = parent.hashCode();
        memo.call(router, () -> { assertEquals(expected, parent.hashCode()); return null; });
        var keys = GenerationDensityHashes.Memo.class.getDeclaredField("records"); keys.setAccessible(true);
        assertEquals(WeakReference.class, keys.getType().getComponentType(), "memo entries must not retain structurally rejected native graphs");
        var entries = (WeakReference<?>[])keys.get(memo);
        var retained = java.util.Arrays.stream(entries).filter(entry -> entry != null && entry.get() == parent).findFirst().orElseThrow();
        memo.call(router, () -> {
            for (int i = 0; i < 20; i++) {
                assertEquals(expected, parent.hashCode());
                GenerationDensityHashes.remember(parent, expected);
            }
            assertSame(retained, java.util.Arrays.stream(entries).filter(entry -> entry != null && entry.get() == parent)
                    .findFirst().orElseThrow(), "revisiting the same immutable native key must reuse its weak-reference owner");
            return null;
        });
        retained.clear(); // Deterministic reference processing; no GC scheduling assertion.
        memo.call(router, () -> {
            assertEquals(0, GenerationDensityHashes.cached(parent));
            assertEquals(expected, parent.hashCode());
            assertNotEquals(0, GenerationDensityHashes.cached(parent));
            return null;
        });
        var owner = GenerationDensityHashes.Memo.class.getDeclaredField("router"); owner.setAccessible(true);
        assertEquals(WeakReference.class, owner.getType(), "a reduced climate sampler must not retain unused original-router branches");
        ((WeakReference<?>)owner.get(memo)).clear();
        memo.call(router, () -> {
            assertEquals(0, GenerationDensityHashes.cached(parent), "a cleared captured router disables the memo");
            assertEquals(expected, parent.hashCode()); return null;
        });
        assertTrue(memo.retainedBytes() <= 12_800);
    }

    @Test void actualNativeSamplerKeepsDensityBitsAndOnlyCapturesItsExactTrustedLogicalRouter() throws Exception {
        var sampling = new WorldgenSampling(0x68617368L);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var noise = sampling.logical.noise(context);
        assertNull(GenerationDensityHashes.capture(noise.getNoiseRouter()));
        context.run(() -> {
            assertNotNull(GenerationDensityHashes.capture(noise.getNoiseRouter()));
            assertNull(GenerationDensityHashes.capture(sampling.vanillaNoise.getNoiseRouter()), "a foreign/native config must not inherit a logical scope");
        });
        var accelerated = context.call(() -> sampler(sampling, noise));
        var ordinary = sampler(sampling, noise);
        var a = climate(accelerated, noise, sampling.settings.value());
        var b = climate(ordinary, noise, sampling.settings.value());
        for (int y : new int[]{-64, 64, 319}) for (int x : new int[]{-16, -7, -1}) {
            var point = new DensityFunction.UnblendedNoisePos(x, y, 32 - x);
            for (int i = 0; i < a.length; i++) assertEquals(Double.doubleToRawLongBits(b[i].sample(point)),
                    Double.doubleToRawLongBits(a[i].sample(point)), "actual native climate field " + i);
        }
        var later = sampling.logical.context(context.frame().movedPages(1));
        var laterNoise = sampling.logical.noise(later);
        context.run(() -> assertNull(GenerationDensityHashes.capture(noise.getNoiseRouter()),
                "a displaced bound slot disables the memo without reconstructing the captured old chart"));
        assertSame(laterNoise, sampling.logical.noise(later), "memo admission must leave the newer bound config untouched");
        assertNull(GenerationContext.current());
    }

    @Test void unknownMutableCallbacksForeignRoutersWorkersAndExceptionsKeepUncachedNativeHashes() throws Exception {
        var sampling = new WorldgenSampling(19); var original = sampling.settings.value(); var r = original.noiseRouter();
        var mutable = new CountingSource(1);
        var custom = new NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(), r.lavaNoise(),
                r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(), r.ridges(),
                r.initialDensityWithoutJaggedness(), mutable.square(), r.veinToggle(), r.veinRidged(), r.veinGap());
        var settings = new ChunkGeneratorSettings(original.generationShapeConfig(), original.defaultBlock(), original.defaultFluid(), custom,
                original.surfaceRule(), original.spawnTarget(), original.seaLevel(), original.mobGenerationDisabled(), original.hasAquifers(),
                original.oreVeins(), original.usesLegacyRandom());
        var generator = new LogicalChunkGenerator(sampling.biomes, RegistryEntry.of(settings), new Identifier(WorldgenSampling.SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = generator.context(FrameState.zero(WorldgenSampling.SPACE)); var noise = generator.noise(context);
        context.run(() -> assertNull(GenerationDensityHashes.capture(noise.getNoiseRouter()), "unknown mutable graph must retain ordinary native hashes"));
        var parent = mutable.square(); int before = parent.hashCode(); mutable.id++;
        assertNotEquals(before, parent.hashCode());
        var router = sampling.vanillaNoise.getNoiseRouter(); var memo = new GenerationDensityHashes.Memo(router);
        assertThrows(IllegalStateException.class, () -> memo.call(router, () -> {
            parent.hashCode(); assertNotEquals(0, GenerationDensityHashes.cached(parent));
            memo.call(custom, () -> {
                assertEquals(0, GenerationDensityHashes.cached(parent), "foreign nested binding must suspend an outer memo"); return null;
            });
            assertNotEquals(0, GenerationDensityHashes.cached(parent));
            throw new IllegalStateException("binding failed");
        }));
        assertEquals(0, GenerationDensityHashes.cached(parent));
        var failed = new AtomicReference<Throwable>();
        var worker = new Thread(() -> {
            try { memo.call(router, () -> { assertEquals(0, GenerationDensityHashes.cached(parent)); return null; }); }
            catch (Throwable failure) { failed.set(failure); }
        });
        worker.start(); worker.join(); assertNull(failed.get(), "another worker cannot read a sampler's mutable memo");
    }

    private static ChunkNoiseSampler sampler(WorldgenSampling sampling, NoiseConfig noise) {
        var settings = sampling.settings.value();
        var noStructures = new DensityFunctionTypes.Beardifying() {
            @Override public double sample(NoisePos pos) { return 0; }
            @Override public double minValue() { return 0; }
            @Override public double maxValue() { return 0; }
        };
        var fluid = new AquiferSampler.FluidLevel(settings.seaLevel(), settings.defaultFluid());
        return new ChunkNoiseSampler(4, noise, -16, 32, settings.generationShapeConfig(), noStructures,
                settings, (x, y, z) -> fluid, Blender.getNoBlending());
    }

    private static DensityFunction actual(Method method, ChunkNoiseSampler sampler, DensityFunction key) {
        try { return (DensityFunction)method.invoke(sampler, key); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private static DensityFunction[] climate(ChunkNoiseSampler sampler, NoiseConfig noise, ChunkGeneratorSettings settings) throws Exception {
        var method = ChunkNoiseSampler.class.getDeclaredMethod("createMultiNoiseSampler", NoiseRouter.class, List.class); method.setAccessible(true);
        var c = (MultiNoiseUtil.MultiNoiseSampler)method.invoke(sampler, noise.getNoiseRouter(), settings.spawnTarget());
        return new DensityFunction[]{c.temperature(), c.humidity(), c.continentalness(), c.erosion(), c.depth(), c.weirdness()};
    }

    /** Stable value equality; changing id deliberately models an unknown mutable callback. */
    private static final class CountingSource implements DensityFunction.Base {
        int id, hashes;
        CountingSource(int id) { this.id = id; }
        @Override public int hashCode() { hashes++; return id; }
        @Override public boolean equals(Object value) { return value instanceof CountingSource other && id == other.id; }
        @Override public double sample(NoisePos pos) { return pos.blockX() * .25 + pos.blockY() - pos.blockZ() * .5; }
        @Override public double minValue() { return -100; }
        @Override public double maxValue() { return 100; }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException("fixture"); }
    }
}
