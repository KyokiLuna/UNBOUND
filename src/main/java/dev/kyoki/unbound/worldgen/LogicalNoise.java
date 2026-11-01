package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Replaces only coordinate-bearing leaves, retaining vanilla's interpolation and cache graph. */
final class LogicalNoise {
    // Names are the actual decompiled density nodes, not an assumed list of noise parameter names.
    private static final Set<String> POSITIONAL = Set.of("Noise", "ShiftedNoise", "ShiftA", "ShiftB", "Shift",
            "WeirdScaledSampler", "InterpolatedNoiseSampler", "EndIslands");

    private LogicalNoise() { }

    static NoiseConfig bind(NoiseConfig config, GenerationContext fallback) {
        int[] index = {0};
        NoiseRouter source = config.getNoiseRouter();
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
            String type = function.getClass().getSimpleName();
            if (type.equals("EndIslands")) return new EndLeaf(fallback, new EndIslandNoise(fallback.worldSeed()));
            if (POSITIONAL.contains(type)) return new Leaf(fallback, fallback.generator().tile(fallback.worldSeed()).nodes().get(slot), function.minValue(), function.maxValue(), xzUnit, yUnit);
            if (type.equals("YClampedGradient")) return new VerticalLeaf(fallback, function);
            return function;
        });
    }

    private record EndLeaf(GenerationContext fallback, EndIslandNoise islands) implements DensityFunction.Base {
        @Override public double sample(NoisePos pos) { return islands.sample(context(fallback), pos.blockX(), pos.blockZ()); }
        @Override public double minValue() { return -0.84375; }
        @Override public double maxValue() { return 0.5625; }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException("Runtime logical End islands are not serialized"); }
    }

    static Tile tile(NoiseConfig config) {
        List<DensityFunction> nodes = new ArrayList<>();
        config.getNoiseRouter().apply(function -> { nodes.add(function); return function; });
        return new Tile(config, List.copyOf(nodes));
    }

    record Tile(NoiseConfig config, List<DensityFunction> nodes) { }

    private static GenerationContext context(GenerationContext fallback) {
        GenerationContext active = GenerationContext.current();
        return active != null && active.generator() == fallback.generator() && active.frame().equals(fallback.frame()) ? active : fallback;
    }

    private static final class Leaf implements DensityFunction.Base, GenerationAtlas.Noise3D {
        private final GenerationContext fallback;
        private final DensityFunction source;
        private final double minValue, maxValue;
        private final int xzUnit, yUnit, hash;

        Leaf(GenerationContext fallback, DensityFunction source, double minValue, double maxValue, int xzUnit, int yUnit) {
            this.fallback = fallback; this.source = source; this.minValue = minValue; this.maxValue = maxValue;
            this.xzUnit = xzUnit; this.yUnit = yUnit;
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
            // Each chart still translates the same native world-seed graph. This leaf is the callback;
            // only the existing raw scope and native immutable NoisePos need per-call state.
            return RawOffsetSamples.blend(context, x, logicalY, z, this);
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
