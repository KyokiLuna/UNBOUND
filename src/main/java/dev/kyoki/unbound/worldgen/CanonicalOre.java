package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.random.RandomSplitter;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** OreVeinSampler.java:47-60 uses fixed canonical vein heights and a position-derived random split. */
public final class CanonicalOre {
    private CanonicalOre() { }

    public static int sourceY(GenerationContext context, DensityFunction.NoisePos pos) {
        return context == null ? pos.blockY() : context.sourceY(pos.blockY());
    }

    /** The lambda's i was already projected; only its random split needs canonical seed addressing. */
    public static Random split(GenerationContext context, RandomSplitter splitter, int x, int canonicalY, int z) {
        return context == null ? splitter.split(x, canonicalY, z)
                : context.call(() -> context.withCanonicalY(() -> splitter.split(x, canonicalY, z)));
    }
}
