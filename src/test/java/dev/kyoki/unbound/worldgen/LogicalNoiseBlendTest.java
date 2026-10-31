package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

class LogicalNoiseBlendTest {
    @Test void productionLeavesKeepNativeSourceSamplesAndPageYProjectionBitExact() throws Exception {
        var sampling = new WorldgenSampling(0xb10_4e5eedL);
        var huge = ExactInteger.parse("2^(10^100)");
        var origin = new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge);
        var frames = new FrameState[]{FrameState.zero(WorldgenSampling.SPACE),
                new FrameState(origin, ExactInteger.ZERO).movedPages(-3), new FrameState(origin, ExactInteger.ZERO).movedPages(1)};
        var router = sampling.vanillaNoise.getNoiseRouter();
        DensityFunction[] sources = {router.barrierNoise(), router.fluidLevelSpreadNoise(), router.lavaNoise()};
        int[] xzUnits = {1, 16, 64}, yUnits = {1, 40, 40};
        var constructor = Class.forName("dev.kyoki.unbound.worldgen.LogicalNoise$Leaf").getDeclaredConstructor(
                GenerationContext.class, DensityFunction.class, double.class, double.class, int.class, int.class);
        constructor.setAccessible(true);
        for (var frame : frames) {
            var context = sampling.logical.context(frame);
            for (int field = 0; field < sources.length; field++) {
                DensityFunction nativeSource = sources[field];
                DensityFunction source = new DensityFunction.Base() {
                    @Override public double sample(NoisePos pos) {
                        assertNull(GenerationContext.current(), "native chart sampling must remain inside the raw scope");
                        return nativeSource.sample(pos);
                    }
                    @Override public double minValue() { return nativeSource.minValue(); }
                    @Override public double maxValue() { return nativeSource.maxValue(); }
                    @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException(); }
                };
                int xzUnit = xzUnits[field], yUnit = yUnits[field];
                var leaf = (DensityFunction)constructor.newInstance(context, source, source.minValue(), source.maxValue(), xzUnit, yUnit);
                for (int[] point : new int[][]{{-2049, -1}, {-2048, 0}, {-2047, 1}, {0, 0},
                        {2047, 2049}, {2048, -2048}, {2049, -2049}, {10000, 20000}}) {
                    var pos = new DensityFunction.UnblendedNoisePos(Math.floorDiv(point[0], xzUnit), Math.floorDiv(-37, yUnit), Math.floorDiv(point[1], xzUnit));
                    context.call(() -> {
                        assertReference(context, source, leaf, pos, xzUnit, yUnit);
                        context.withCanonicalY(() -> { assertReference(context, source, leaf, pos, xzUnit, yUnit); return null; });
                        assertReference(context, source, leaf, pos, xzUnit, yUnit);
                        return null;
                    });
                    assertNull(GenerationContext.current());
                }
            }
        }
    }

    private static void assertReference(GenerationContext context, DensityFunction source, DensityFunction leaf,
            DensityFunction.NoisePos pos, int xzUnit, int yUnit) {
        int y = Math.floorDiv(context.sourceY(Math.multiplyExact(pos.blockY(), yUnit)), yUnit);
        double expected = 0;
        for (var sample : context.address().samples(Math.multiplyExact(pos.blockX(), xzUnit), Math.multiplyExact(pos.blockZ(), xzUnit))) {
            double nativeValue = GenerationContext.raw(() -> source.sample(new DensityFunction.UnblendedNoisePos(
                    Math.floorDiv(sample.noiseX(), xzUnit), y, Math.floorDiv(sample.noiseZ(), xzUnit))));
            expected += sample.weight() * nativeValue;
        }
        assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(leaf.sample(pos)));
        assertSame(context, GenerationContext.current());
    }
}
