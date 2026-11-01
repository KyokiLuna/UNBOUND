package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.util.Objects;
import net.minecraft.server.world.ServerWorld;

/** Completed native-Y stages shared by vertical projections of one exact horizontal frame. */
final class GenerationSourceRepository {
    private static final int CACHE_ENTRIES = 4096;
    private static final long CACHE_BYTES = 32L << 20;
    private final LogicalChunkGenerator generator;
    private final GenerationContext context;
    private final GenerationStageWork stages = new GenerationStageWork();
    private final FeatureIsolation.RecipeCache recipes = new FeatureIsolation.RecipeCache(CACHE_ENTRIES, CACHE_BYTES, stages);
    private final FeatureIsolation.CompletedCache completed = new FeatureIsolation.CompletedCache(CACHE_ENTRIES, CACHE_BYTES, stages);
    private volatile GenerationRawSource source;

    GenerationSourceRepository(LogicalChunkGenerator generator, GenerationContext target) {
        this.generator = Objects.requireNonNull(generator);
        if (target.generator() != generator || target.samplingIdentity() != generator.samplingIdentity())
            throw new IllegalArgumentException("Source repository belongs to another generator or sampling lifetime");
        context = generator.context(new FrameState(target.frame().origin(), ExactInteger.ZERO));
    }

    boolean matches(GenerationContext target) {
        return target.generator() == generator && target.samplingIdentity() == context.samplingIdentity()
                && target.frame().origin().equals(context.frame().origin());
    }

    void requireCompatible(GenerationContext target) {
        if (!matches(target)) throw new IllegalArgumentException("Source repository belongs to another exact horizontal frame");
    }

    GenerationContext context() { return context; }
    GenerationStageWork stages() { return stages; }
    FeatureIsolation.RecipeCache recipes() { return recipes; }
    FeatureIsolation.CompletedCache completed() { return completed; }

    GenerationRawSource source(ServerWorld world) {
        if (!generator.owns(Objects.requireNonNull(world)))
            throw new IllegalArgumentException("Source repository belongs to another live world");
        GenerationRawSource present = source;
        if (present != null) return present;
        synchronized (this) {
            present = source;
            if (present == null) source = present = new GenerationRawSource(generator, world, context, stages, recipes::center);
        }
        return present;
    }
}
