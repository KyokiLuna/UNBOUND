package dev.kyoki.unbound.worldgen;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.math.noise.OctaveSimplexNoiseSampler;
import net.minecraft.util.math.random.CheckedRandom;

/** The few legacy simplex fields use known units at their call sites, before scaling loses the block address. */
public final class SimplexNoise {
    public static final long FOLIAGE = 2345L, TEMPERATURE = 1234L, FROZEN_OCEAN = 3456L;
    private record Key(long seed, long field) { }
    private static final Map<Key, OctaveSimplexNoiseSampler> CACHE = new LinkedHashMap<>(128, .75f, true);
    private SimplexNoise() { }

    private static synchronized OctaveSimplexNoiseSampler sampler(long seed, long field) {
        Key key = new Key(seed, field);
        var sampler = CACHE.get(key);
        if (sampler == null) {
            sampler = new OctaveSimplexNoiseSampler(new CheckedRandom(seed ^ field), field == FROZEN_OCEAN ? List.of(-2, -1, 0) : List.of(0));
            CACHE.put(key, sampler);
            if (CACHE.size() > 128) CACHE.remove(CACHE.keySet().iterator().next());
        }
        return sampler;
    }

    public static double sample(GenerationContext context, long field, int physicalX, int physicalZ, double scale, boolean useOrigin) {
        double result = 0;
        for (var domain : context.address().samples(physicalX, physicalZ)) {
            result += domain.weight() * sampler(domain.seed(), field).sample(domain.sampleX() * scale, domain.sampleZ() * scale, useOrigin);
        }
        return result;
    }
}
