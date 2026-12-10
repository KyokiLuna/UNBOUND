package dev.kyoki.unbound.worldgen;

import com.google.common.collect.ImmutableList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.world.gen.ChainedBlockSource;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** Preserve native short-circuit sampling without an iterator for its exact immutable list owners. */
public final class NativeBlockSourceSampling {
    private static final Class<?> ARRAY_LIST = ImmutableList.of(0, 1).getClass();
    private static final Class<?> SINGLETON_LIST = ImmutableList.of(0).getClass();

    private NativeBlockSourceSampling() { }

    public static BlockState sample(ChunkNoiseSampler.BlockStateSampler source, DensityFunction.NoisePos position) {
        if (source instanceof ChainedBlockSource chain) {
            var samplers = chain.samplers();
            // The record also accepts arbitrary Lists. Preserve their iterator, mutation and
            // exception behavior; only native Guava array/singleton owners have pure indexed reads.
            if (nativeList(samplers)) {
                int size = samplers.size();
                if (size == 1 || size == 2) {
                    BlockState first = samplers.get(0).sample(position);
                    return first != null || size == 1 ? first : samplers.get(1).sample(position);
                }
            }
        }
        return source.sample(position);
    }
    static boolean nativeList(List<?> list) {
        return list != null && (list.getClass() == ARRAY_LIST || list.getClass() == SINGLETON_LIST);
    }

}
