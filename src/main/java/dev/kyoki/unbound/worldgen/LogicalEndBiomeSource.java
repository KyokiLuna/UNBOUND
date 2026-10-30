package dev.kyoki.unbound.worldgen;

import com.mojang.serialization.Codec;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.densityfunction.DensityFunction;

/** Native End biome thresholds, with its central biome disk addressed in logical chunks. */
public final class LogicalEndBiomeSource extends BiomeSource {
    public static final Codec<LogicalEndBiomeSource> CODEC = TheEndBiomeSource.CODEC.fieldOf("source").xmap(LogicalEndBiomeSource::new, LogicalEndBiomeSource::source).codec();
    private final TheEndBiomeSource source;
    private final Map<RegistryKey<Biome>, RegistryEntry<Biome>> biomes;

    public LogicalEndBiomeSource(TheEndBiomeSource source) {
        this.source = source;
        biomes = source.getBiomes().stream().collect(Collectors.toUnmodifiableMap(entry -> entry.getKey().orElseThrow(), Function.identity()));
    }

    public TheEndBiomeSource source() { return source; }
    @Override protected Codec<? extends BiomeSource> getCodec() { return CODEC; }
    @Override protected Stream<RegistryEntry<Biome>> biomeStream() { return source.getBiomes().stream(); }

    @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler noise) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return source.getBiome(x, y, z, noise);
        if (EndGenerationAddress.centralBiome(context.frame().origin(), x, z)) return biomes.get(BiomeKeys.THE_END);
        // The native source samples at the containing chunk's center (TheEndBiomeSource.java:61-63).
        int sampleX = Math.addExact(Math.multiplyExact(Math.floorDiv(x, 4), 16), 8);
        int sampleZ = Math.addExact(Math.multiplyExact(Math.floorDiv(z, 4), 16), 8);
        double density = noise.erosion().sample(new DensityFunction.UnblendedNoisePos(sampleX, Math.multiplyExact(y, 4), sampleZ));
        RegistryKey<Biome> key = density > 0.25 ? BiomeKeys.END_HIGHLANDS : density >= -0.0625 ? BiomeKeys.END_MIDLANDS
                : density < -0.21875 ? BiomeKeys.SMALL_END_ISLANDS : BiomeKeys.END_BARRENS;
        return biomes.get(key);
    }
}
