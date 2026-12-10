package dev.kyoki.unbound.worldgen;

import com.google.common.collect.ImmutableList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.util.List;
import net.minecraft.world.gen.StructureWeightSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;

/** Admission for the zero-valued native structure weight operand inside the final cell cache. */
public final class NativeStructureWeights {
    private static final Class<?> NATIVE_ITERATOR = new ObjectArrayList<>().iterator().getClass();
    private static final Class<?> NATIVE_STARTS = ImmutableList.of().getClass();
    private static final Class<?> NATIVE_SINGLE_START = ImmutableList.of(1).getClass();

    public interface FactoryResult {
        boolean unbound$emptyFactoryWeights();
    }

    private NativeStructureWeights() { }

    public static boolean nativeStartsTraversal(List<?> starts) {
        // The native accessor builds these Guava lists. A custom list could retain
        // the factory's consumer and use it to append to both weight lists later.
        return starts.getClass() == NATIVE_STARTS || starts.getClass() == NATIVE_SINGLE_START;
    }

    public static boolean emptyFactoryInputs(ObjectListIterator<?> pieces, ObjectListIterator<?> junctions) {
        return emptyNativeIterator(pieces) && emptyNativeIterator(junctions);
    }

    private static boolean emptyNativeIterator(ObjectListIterator<?> iterator) {
        // A cursor at the end of a nonempty list can also report no next item.
        return iterator != null && iterator.getClass() == NATIVE_ITERATOR && !iterator.hasPrevious() && !iterator.hasNext();
    }

    static DensityFunctionTypes.BinaryOperation emptyAddition(DensityFunction root) {
        if (!(root instanceof DensityFunctionTypes.BinaryOperation add)
                || add.type() != DensityFunctionTypes.BinaryOperationLike.Type.ADD) return null;
        var weights = add.argument2();
        return weights.getClass() == StructureWeightSampler.class && weights instanceof FactoryResult factory
                && factory.unbound$emptyFactoryWeights() ? add : null;
    }

    static void addZeros(double[] densities) {
        // IEEE addition by positive zero intentionally turns negative zero into positive zero.
        for (int i = 0; i < densities.length; i++) densities[i] += 0.0;
    }

    /** The first operand already ran. Recreate the native right operand if its fence changed. */
    static void finishNativeAddition(DensityFunction right, double[] densities, DensityFunction.EachApplier applier) {
        double[] weights = new double[densities.length];
        right.fill(weights, applier);
        for (int i = 0; i < densities.length; i++) densities[i] += weights[i];
    }
}
