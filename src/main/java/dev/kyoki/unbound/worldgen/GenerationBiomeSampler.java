package dev.kyoki.unbound.worldgen;

import java.util.function.Supplier;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Avoid terrain graph binding in the native sampler discarded after an immutable BIOMES publication. */
public final class GenerationBiomeSampler {
    private static final ThreadLocal<Request> REQUEST = new ThreadLocal<>();
    private static final ThreadLocal<NoiseRouter> CONSTRUCTOR = new ThreadLocal<>();
    private record Request(GenerationContext context, boolean canonicalY, Chunk chunk, NoiseConfig noise) { }

    private GenerationBiomeSampler() { }

    static <T> T immutableBiomes(GenerationContext context, Chunk chunk, NoiseConfig noise, Supplier<T> action) {
        // Unknown density callbacks may observe construction order. They keep the complete native graph.
        if (!context.generator().tile(context.worldSeed()).nativeChart()) return action.get();
        Request previous = REQUEST.get();
        REQUEST.set(new Request(context, context.canonicalY(), chunk, noise));
        try { return action.get(); }
        finally { REQUEST.set(previous); }
    }

    /** Called only after native structure-weight arguments have been evaluated. */
    public static ChunkNoiseSampler create(Chunk chunk, NoiseConfig noise, DensityFunctionTypes.Beardifying beard,
            ChunkGeneratorSettings settings, AquiferSampler.FluidLevelSampler fluids, Blender blender) {
        Request request = REQUEST.get();
        if (request == null || request.chunk() != chunk || request.noise() != noise
                || GenerationContext.current() != request.context() || request.canonicalY() != request.context().canonicalY())
            return ChunkNoiseSampler.create(chunk, noise, beard, settings, fluids, blender);
        NoiseRouter previous = CONSTRUCTOR.get();
        CONSTRUCTOR.set(noise.getNoiseRouter());
        try { return ChunkNoiseSampler.create(chunk, noise, beard, settings, fluids, blender); }
        finally { CONSTRUCTOR.set(previous); }
    }

    public static NoiseRouter bind(NoiseRouter router, DensityFunction.DensityFunctionVisitor visitor) {
        if (CONSTRUCTOR.get() != router) return router.apply(visitor);
        DensityFunction zero = DensityFunctionTypes.zero();
        // Keep all six climate graphs and their native left-to-right binding order. The nine
        // terrain-only roots are never used before this sampler and its private chunk are discarded.
        return new NoiseRouter(zero, zero, zero, zero, router.temperature(), router.vegetation(), router.continents(),
                router.erosion(), router.depth(), router.ridges(), zero, zero, zero, zero, zero).apply(visitor);
    }
}
