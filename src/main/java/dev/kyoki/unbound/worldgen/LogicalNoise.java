package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Replaces only coordinate-bearing leaves, retaining vanilla's interpolation and cache graph. */
final class LogicalNoise {
    // Class literals survive Loom remapping. A foreign node can share any vanilla simple name.
    private static final Set<Class<?>> POSITIONAL = Set.of(DensityFunctionTypes.Noise.class,
            DensityFunctionTypes.ShiftedNoise.class, DensityFunctionTypes.ShiftA.class,
            DensityFunctionTypes.ShiftB.class, DensityFunctionTypes.Shift.class,
            DensityFunctionTypes.WeirdScaledSampler.class, InterpolatedNoiseSampler.class);

    private LogicalNoise() { }

    static NoiseConfig bind(NoiseConfig config, GenerationContext fallback) {
        int[] index = {0};
        NoiseRouter source = config.getNoiseRouter();
        // Packaged v11 traversed the graph but replaced none of the remapped vanilla leaves.
        // Preserve that traversal and the second NoiseConfig pass, including the surface hooks.
        if (fallback.generator().packagedV11Density())
            return fallback.generator().createBoundNoise(source.apply(node -> node), fallback.frame());
        NoiseRouter router = new NoiseRouter(
                bind(source.barrierNoise(), fallback, index, 1, 1), bind(source.fluidLevelFloodednessNoise(), fallback, index, 1, 1),
                bind(source.fluidLevelSpreadNoise(), fallback, index, 16, 40), bind(source.lavaNoise(), fallback, index, 64, 40),
                bind(source.temperature(), fallback, index, 1, 1), bind(source.vegetation(), fallback, index, 1, 1),
                bind(source.continents(), fallback, index, 1, 1), bind(source.erosion(), fallback, index, 1, 1),
                bind(source.depth(), fallback, index, 1, 1), bind(source.ridges(), fallback, index, 1, 1),
                bind(source.initialDensityWithoutJaggedness(), fallback, index, 1, 1), bind(source.finalDensity(), fallback, index, 1, 1),
                bind(source.veinToggle(), fallback, index, 1, 1), bind(source.veinRidged(), fallback, index, 1, 1), bind(source.veinGap(), fallback, index, 1, 1));
        return fallback.generator().createBoundNoise(router, fallback.frame());
    }

    private static DensityFunction bind(DensityFunction field, GenerationContext fallback, int[] index, int xzUnit, int yUnit) {
        return field.apply(function -> {
            int slot = index[0]++;
            Class<?> type = function.getClass();
            if (type == DensityFunctionTypes.EndIslands.class) return new EndLeaf(fallback, new EndIslandNoise(fallback.worldSeed()));
            if (POSITIONAL.contains(type)) {
                var tile = fallback.generator().tile(fallback.worldSeed());
                return new Leaf(fallback, tile.nodes().get(slot), function.minValue(), function.maxValue(), xzUnit, yUnit, tile.nativeChart());
            }
            if (type == DensityFunctionTypes.YClampedGradient.class) return new VerticalLeaf(fallback, function);
            return function;
        });
    }

    /** Only an exact original root Leaf may acquire a per-native-sampler quart cache. */
    static Integer quartClimateYOffset(DensityFunction function, GenerationContext captured) {
        if (!(function instanceof Leaf leaf) || !leaf.nativeChart || leaf.xzUnit != 1 || leaf.yUnit != 1
                || leaf.fallback.generator() != captured.generator() || !leaf.fallback.frame().equals(captured.frame())
                || leaf.fallback.samplingIdentity() != captured.samplingIdentity()
                || !GenerationQuartCache.independent(leaf.source)) return null;
        try { return leaf.fallback.yOffset(); }
        catch (IllegalArgumentException outsideSourceChart) { return null; }
    }

    private record EndLeaf(GenerationContext fallback, EndIslandNoise islands) implements DensityFunction.Base {
        @Override public double sample(NoisePos pos) { return islands.sample(context(fallback), pos.blockX(), pos.blockZ()); }
        @Override public double minValue() { return -0.84375; }
        @Override public double maxValue() { return 0.5625; }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException("Runtime logical End islands are not serialized"); }
    }

    static Tile tile(NoiseConfig config) {
        List<DensityFunction> nodes = new ArrayList<>();
        Set<DoublePerlinNoiseSampler> samplers = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean[] nativeChart = {true};
        config.getNoiseRouter().apply(new DensityFunction.DensityFunctionVisitor() {
            @Override public DensityFunction apply(DensityFunction function) {
                nodes.add(function);
                Class<?> type = function.getClass();
                // These native sample paths use pure density arithmetic, native noise and the
                // supplied NoisePos. Unknown children retain the old raw CURRENT scope.
                nativeChart[0] &= type.getEnclosingClass() == DensityFunctionTypes.class || type == InterpolatedNoiseSampler.class;
                if (function instanceof DensityFunctionTypes.Spline spline) nativeChart[0] &= nativeChartSpline(spline.spline());
                return function;
            }
            @Override public DensityFunction.Noise apply(DensityFunction.Noise noise) {
                if (noise.noise() != null) samplers.add(noise.noise());
                return noise;
            }
        });
        // The tile owns this separate NoiseConfig; bound surface samplers are never marked.
        // Publish the one-way marks before the immutable tile becomes visible to workers.
        if (nativeChart[0]) for (var sampler : samplers) ((LogicalSampler)sampler).unbound$markNativeChart();
        return new Tile(config, List.copyOf(nodes), nativeChart[0]);
    }

    private static boolean nativeChartSpline(net.minecraft.util.math.Spline<?, ?> spline) {
        if (spline.getClass() == net.minecraft.util.math.Spline.FixedFloatFunction.class) return true;
        if (!(spline instanceof net.minecraft.util.math.Spline.Implementation<?, ?> points)
                || !points.locationFunction().getClass().equals(DensityFunctionTypes.Spline.DensityFunctionWrapper.class)) return false;
        for (var value : points.values()) if (!nativeChartSpline(value)) return false;
        return true;
    }

    record Tile(NoiseConfig config, List<DensityFunction> nodes, boolean nativeChart) { }

    private static GenerationContext context(GenerationContext fallback) {
        GenerationContext active = GenerationContext.current();
        return active != null && active.generator() == fallback.generator() && active.frame().equals(fallback.frame()) ? active : fallback;
    }

    private static final class Leaf implements DensityFunction.Base, GenerationAtlas.Noise3D {
        private final GenerationContext fallback;
        private final DensityFunction source;
        private final double minValue, maxValue;
        private final int xzUnit, yUnit, hash;
        private final boolean nativeChart;

        Leaf(GenerationContext fallback, DensityFunction source, double minValue, double maxValue, int xzUnit, int yUnit) {
            this(fallback, source, minValue, maxValue, xzUnit, yUnit, false);
        }

        Leaf(GenerationContext fallback, DensityFunction source, double minValue, double maxValue, int xzUnit, int yUnit, boolean nativeChart) {
            this.fallback = fallback; this.source = source; this.minValue = minValue; this.maxValue = maxValue;
            this.xzUnit = xzUnit; this.yUnit = yUnit; this.nativeChart = nativeChart;
            // The source is the immutable tile router, not a native chunk's mutable cache graph.
            // Preserve the former record hash exactly, without traversing that router on every
            // ChunkNoiseSampler.actualDensityFunctionCache lookup.
            int value = Objects.hashCode(fallback);
            value = 31 * value + Objects.hashCode(source);
            value = 31 * value + Double.hashCode(minValue);
            value = 31 * value + Double.hashCode(maxValue);
            value = 31 * value + Integer.hashCode(xzUnit);
            hash = 31 * value + Integer.hashCode(yUnit);
        }

        @Override public boolean equals(Object value) {
            return value == this || value instanceof Leaf other
                    && Objects.equals(fallback, other.fallback) && Objects.equals(source, other.source)
                    && Double.doubleToLongBits(minValue) == Double.doubleToLongBits(other.minValue)
                    && Double.doubleToLongBits(maxValue) == Double.doubleToLongBits(other.maxValue)
                    && xzUnit == other.xzUnit && yUnit == other.yUnit;
        }
        @Override public int hashCode() { return hash; }
        @Override public double minValue() { return minValue; }
        @Override public double maxValue() { return maxValue; }
        @Override public double sample(NoisePos pos) {
            GenerationContext context = context(fallback);
            int logicalY = Math.floorDiv(context.sourceY(Math.multiplyExact(pos.blockY(), yUnit)), yUnit);
            int x = Math.multiplyExact(pos.blockX(), xzUnit), z = Math.multiplyExact(pos.blockZ(), xzUnit);
            // Trusted native samplers cannot remap these already-translated chart positions.
            // Unknown graph children retain the generic raw scope and its prior semantics.
            if (nativeChart && xzUnit == 1 && yUnit == 1 && source.getClass() == InterpolatedNoiseSampler.class)
                return RawOffsetSamples.blendNativeInterpolated(context, (InterpolatedNoiseSampler)source, x, logicalY, z, this);
            return nativeChart ? RawOffsetSamples.blendNativeChart(context, x, logicalY, z, this)
                    : RawOffsetSamples.blend(context, x, logicalY, z, this);
        }
        @Override public double sample(int x, int y, int z) {
            return source.sample(new UnblendedNoisePos(Math.floorDiv(x, xzUnit), y, Math.floorDiv(z, xzUnit)));
        }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException("Runtime frame leaf is not serialized"); }
    }

    private record VerticalLeaf(GenerationContext fallback, DensityFunction source) implements DensityFunction.Base {
        @Override public double sample(NoisePos pos) {
            GenerationContext context = context(fallback);
            return source.sample(new UnblendedNoisePos(pos.blockX(), context.sourceY(pos.blockY()), pos.blockZ()));
        }
        @Override public double minValue() { return source.minValue(); }
        @Override public double maxValue() { return source.maxValue(); }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException("Runtime frame leaf is not serialized"); }
    }
}
