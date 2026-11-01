package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import org.junit.jupiter.api.Test;

class LogicalNoiseLeafIdentityTest {
    /** The exact old components let Java's own record implementation define the expected identity. */
    private record PreviousLeaf(GenerationContext fallback, DensityFunction source, double minValue, double maxValue,
            int xzUnit, int yUnit) { }

    @Test void equalLeavesKeepTheOriginalRecordHashAndTheActualNativeCacheIdentityWithoutRehashingSources() throws Exception {
        var sampling = new WorldgenSampling(0x4c45414648415348L);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var a = new CountingSource(7); var b = new CountingSource(7); var baselineSource = new CountingSource(7);
        var first = leaf(context, a, -1.25, 2.5, 16, 40);
        var equal = leaf(context, b, -1.25, 2.5, 16, 40);
        int expectedHash = new PreviousLeaf(context, baselineSource, -1.25, 2.5, 16, 40).hashCode();
        assertEquals(expectedHash, first.hashCode()); assertEquals(expectedHash, equal.hashCode());
        assertEquals(first, equal); assertEquals(equal, first);
        assertEquals(1, a.hashes); assertEquals(1, b.hashes);

        var config = sampling.settings.value();
        var fluid = new AquiferSampler.FluidLevel(config.seaLevel(), config.defaultFluid());
        var noStructures = new DensityFunctionTypes.Beardifying() {
            @Override public double sample(NoisePos pos) { return 0; }
            @Override public double minValue() { return 0; }
            @Override public double maxValue() { return 0; }
        };
        var nativeSampler = new ChunkNoiseSampler(1, sampling.vanillaNoise, -16, 32, config.generationShapeConfig(),
                noStructures, config, (x, y, z) -> fluid, Blender.getNoBlending());
        Method cache = ChunkNoiseSampler.class.getDeclaredMethod("getActualDensityFunction", DensityFunction.class);
        cache.setAccessible(true);
        assertSame(first, cache.invoke(nativeSampler, first));
        for (int i = 0; i < 100; i++) {
            assertSame(first, cache.invoke(nativeSampler, equal), "equal leaves must select the same native cache entry");
            assertSame(first, cache.invoke(nativeSampler, first));
        }
        assertEquals(1, a.hashes, "native cache probes do not traverse the immutable source hash again");
        assertEquals(1, b.hashes);
        assertEquals(-1.25, first.minValue()); assertEquals(2.5, first.maxValue());
    }

    @Test void allOldComponentsNaNsSignedZerosAndCollidingSourcesRetainRecordEquality() throws Exception {
        var sampling = new WorldgenSampling(17);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var other = sampling.logical.context(context.frame().movedPages(-1));
        var a = new CountingSource(1); var equal = new CountingSource(1); var collision = new CountingSource(2);
        Object[][] components = {
                {context, a, -1.0, 2.0, 1, 1}, {context, equal, -1.0, 2.0, 1, 1},
                {other, a, -1.0, 2.0, 1, 1}, {context, collision, -1.0, 2.0, 1, 1},
                {context, a, -2.0, 2.0, 1, 1}, {context, a, -1.0, 3.0, 1, 1},
                {context, a, -1.0, 2.0, 16, 1}, {context, a, -1.0, 2.0, 1, 40},
                {context, a, -0.0, 2.0, 1, 1}, {context, a, 0.0, 2.0, 1, 1},
                {context, a, Double.longBitsToDouble(0x7ff8000000000001L), Double.NaN, 1, 1},
                {context, a, Double.longBitsToDouble(0x7ff8000000000002L), Double.NaN, 1, 1}
        };
        var leaves = new DensityFunction[components.length]; var old = new PreviousLeaf[components.length];
        for (int i = 0; i < components.length; i++) {
            var values = components[i];
            var fallback = (GenerationContext)values[0]; var source = (DensityFunction)values[1];
            double min = (Double)values[2], max = (Double)values[3]; int xz = (Integer)values[4], y = (Integer)values[5];
            leaves[i] = leaf(fallback, source, min, max, xz, y);
            old[i] = new PreviousLeaf(fallback, source, min, max, xz, y);
            assertEquals(old[i].hashCode(), leaves[i].hashCode());
        }
        var nativeStyleMap = new HashMap<DensityFunction, DensityFunction>();
        for (int i = 0; i < leaves.length; i++) {
            for (int j = 0; j < leaves.length; j++) assertEquals(old[i].equals(old[j]), leaves[i].equals(leaves[j]));
            nativeStyleMap.putIfAbsent(leaves[i], leaves[i]);
        }
        assertEquals(components.length - 2, nativeStyleMap.size(), "only equal source records and equivalent NaNs share an entry");
        assertEquals(leaves[0].hashCode(), leaves[3].hashCode(), "an unequal native source may collide without sharing a cache entry");
        assertNotEquals(leaves[0], leaves[3]);
    }

    private static DensityFunction leaf(GenerationContext context, DensityFunction source, double min, double max, int xz, int y) throws Exception {
        Class<?> type = Class.forName(LogicalNoise.class.getName() + "$Leaf");
        Constructor<?> constructor = type.getDeclaredConstructor(GenerationContext.class, DensityFunction.class,
                double.class, double.class, int.class, int.class);
        constructor.setAccessible(true);
        return (DensityFunction)constructor.newInstance(context, source, min, max, xz, y);
    }

    /** Immutable value identity; the counter observes hash traversal without changing its result. */
    private static final class CountingSource implements DensityFunction.Base {
        private final int id;
        int hashes;
        CountingSource(int id) { this.id = id; }
        @Override public boolean equals(Object value) { return value instanceof CountingSource other && id == other.id; }
        @Override public int hashCode() { hashes++; return 0x51a7; }
        @Override public double sample(NoisePos pos) { return pos.blockX() * .25 + pos.blockY() - pos.blockZ() * .5; }
        @Override public double minValue() { return -100; }
        @Override public double maxValue() { return 100; }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException("fixture"); }
    }
}
