package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;

/** Native interpolation callbacks, preserving unknown List.forEach behavior without hot-path lambdas. */
public final class NativeInterpolation {
    public interface Interpolator {
        void unbound$interpolateX(double delta);
        void unbound$interpolateY(double delta);
        void unbound$interpolateZ(double delta);
    }

    private NativeInterpolation() { }

    private static boolean nativeCallbacks(Object owner, List<ChunkNoiseSampler.DensityInterpolator> callbacks) {
        if (owner == null || owner.getClass() != ChunkNoiseSampler.class
                || !(owner instanceof AquiferNeighborhood.Source source) || !source.unbound$nativeAquiferOwner()
                || callbacks == null || callbacks.getClass() != ArrayList.class) return false;
        // Check the whole callback set before invoking any member. Unknown callbacks can mutate
        // the list or throw; only the original forEach retains their native fail-fast behavior.
        for (int index = 0, size = callbacks.size(); index < size; index++) {
            Object callback = callbacks.get(index);
            if (callback == null || callback.getClass() != ChunkNoiseSampler.DensityInterpolator.class
                    || !(callback instanceof Interpolator)) return false;
        }
        return true;
    }

    public static void x(Object owner, List<ChunkNoiseSampler.DensityInterpolator> callbacks, double delta) {
        if (nativeCallbacks(owner, callbacks)) {
            for (int index = 0, size = callbacks.size(); index < size; index++)
                ((Interpolator)callbacks.get(index)).unbound$interpolateX(delta);
        } else callbacks.forEach(callback -> ((Interpolator)callback).unbound$interpolateX(delta));
    }

    public static void y(Object owner, List<ChunkNoiseSampler.DensityInterpolator> callbacks, double delta) {
        if (nativeCallbacks(owner, callbacks)) {
            for (int index = 0, size = callbacks.size(); index < size; index++)
                ((Interpolator)callbacks.get(index)).unbound$interpolateY(delta);
        } else callbacks.forEach(callback -> ((Interpolator)callback).unbound$interpolateY(delta));
    }

    public static void z(Object owner, List<ChunkNoiseSampler.DensityInterpolator> callbacks, double delta) {
        if (nativeCallbacks(owner, callbacks)) {
            for (int index = 0, size = callbacks.size(); index < size; index++)
                ((Interpolator)callbacks.get(index)).unbound$interpolateZ(delta);
        } else callbacks.forEach(callback -> ((Interpolator)callback).unbound$interpolateZ(delta));
    }
}
