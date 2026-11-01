package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationProjection;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Reuses a proven Y-independent final logical climate value at exact native quart points. */
public final class GenerationQuartCache {
    private GenerationQuartCache() { }

    /** Thin native record access; no density graph or native node identity is changed. */
    public interface Shifted {
        DensityFunction unbound$shiftX();
        DensityFunction unbound$shiftY();
        DensityFunction unbound$shiftZ();
        double unbound$yScale();
    }

    /** The existing captured native sampler hook alone calls this during climate binding. */
    public static DensityFunction bind(DensityFunction function, DensityFunction.DensityFunctionVisitor visitor, NoiseRouter router) {
        DensityFunction original = function.apply(visitor);
        GenerationContext context = GenerationContext.current();
        if (context == null || !context.generator().hasBoundRouter(context, router)) return original;
        Integer offset = LogicalNoise.quartClimateYOffset(function, context);
        if (offset == null) return original;
        // Pass the already-bound original directly to the native visitor. Applying the complete
        // wrapper recursively again would duplicate binding work and risk wrapping our own guard.
        DensityFunction cached = visitor.apply(DensityFunctionTypes.flatCache(original));
        return new Points(original, cached, context, offset);
    }

    static boolean independent(DensityFunction source) {
        if (!nativeType(source, "ShiftedNoise") || !(source instanceof Shifted shifted)
                || Double.doubleToRawLongBits(shifted.unbound$yScale()) != 0L) return false;
        DensityFunction y = shifted.unbound$shiftY();
        if (!nativeType(y, "Constant") || Double.doubleToRawLongBits(y.minValue()) != 0L
                || Double.doubleToRawLongBits(y.maxValue()) != 0L) return false;
        return horizontalShift(shifted.unbound$shiftX()) && horizontalShift(shifted.unbound$shiftZ());
    }

    private static boolean horizontalShift(DensityFunction function) {
        // These exact raw source records only delegate. Arbitrary Wrapper implementations,
        // native arithmetic nodes and already-bound mutable native caches are not admitted.
        while (true) {
            if (nativeType(function, "Wrapping") && function instanceof DensityFunctionTypes.Wrapper wrapper)
                function = wrapper.wrapped();
            else if (function.getClass() == DensityFunctionTypes.RegistryEntryHolder.class)
                function = ((DensityFunctionTypes.RegistryEntryHolder)function).function().value();
            else return nativeType(function, "ShiftA") || nativeType(function, "ShiftB");
        }
    }

    private static boolean nativeType(DensityFunction function, String name) {
        Class<?> type = function.getClass();
        return type.getEnclosingClass() == DensityFunctionTypes.class && type.getSimpleName().equals(name);
    }

    /** Native FlatCache owns its ordinary per-sampler array; no worker/global memo is added. */
    static final class Points implements DensityFunction.Base {
        private final DensityFunction original, cached;
        private final LogicalChunkGenerator generator;
        private final Object samplingIdentity;
        private final int yOffset;

        Points(DensityFunction original, DensityFunction cached, GenerationContext captured, int yOffset) {
            this.original = original; this.cached = cached; this.yOffset = yOffset;
            this.generator = captured.generator(); this.samplingIdentity = captured.samplingIdentity();
        }

        @Override public double sample(NoisePos pos) {
            if (((pos.blockX() | pos.blockZ()) & 3) != 0) return original.sample(pos);
            GenerationContext active = GenerationContext.current();
            // The old Leaf deliberately accepts a matching active frame from another sampling
            // lifetime. Its original source must decide that mixed-lifetime query, not this array.
            if (active != null && active.samplingIdentity() != samplingIdentity
                    && active.generator() == generator) return original.sample(pos);
            try { GenerationProjection.sampleYFromCheckedOffset(yOffset, pos.blockY()); }
            catch (IllegalArgumentException | ArithmeticException outside) {
                // Canonical-Y may still make this point valid. The original Leaf decides;
                // no cached result may conceal its finite source-chart validation.
                return original.sample(pos);
            }
            // Native FlatCache itself delegates exact points outside its cached rectangle.
            return cached.sample(pos);
        }
        @Override public double minValue() { return original.minValue(); }
        @Override public double maxValue() { return original.maxValue(); }
        @Override public CodecHolder<? extends DensityFunction> getCodecHolder() {
            throw new UnsupportedOperationException("Native logical climate caches are not serialized");
        }
    }
}
