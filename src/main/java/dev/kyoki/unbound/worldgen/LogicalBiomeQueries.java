package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Runtime biome queries sample the generated logical field without requesting any chunk stage. */
public final class LogicalBiomeQueries {
    private final GenerationContext context;
    private final Registry<Biome> biomes;
    private MultiNoiseUtil.MultiNoiseSampler nativeSampler;

    LogicalBiomeQueries(GenerationContext context, Registry<Biome> biomes) {
        this.context = context; this.biomes = biomes;
    }

    public static RegistryEntry<Biome> stored(ServerWorld world, ChunkGenerator generator, BiomeSource source,
            int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler vanillaSampler) {
        if (!(generator instanceof LogicalChunkGenerator logical)) return source.getBiome(x, y, z, vanillaSampler);
        return capture(world, logical).sample(x, y, z);
    }

    public static Pair<BlockPos, RegistryEntry<Biome>> locate(ServerWorld world, ChunkGenerator generator, BiomeSource source,
            BlockPos origin, int radius, int horizontalInterval, int verticalInterval, Predicate<RegistryEntry<Biome>> predicate,
            MultiNoiseUtil.MultiNoiseSampler vanillaSampler, WorldView view) {
        if (!(generator instanceof LogicalChunkGenerator logical))
            return source.locateBiome(origin, radius, horizontalInterval, verticalInterval, predicate, vanillaSampler, view);
        return capture(world, logical).locate(origin, radius, horizontalInterval, verticalInterval, predicate, view);
    }

    private static LogicalBiomeQueries capture(ServerWorld world, LogicalChunkGenerator generator) {
        return new LogicalBiomeQueries(generator.context(), world.getRegistryManager().get(RegistryKeys.BIOME));
    }

    RegistryEntry<Biome> sample(int biomeX, int biomeY, int biomeZ) {
        int x = Math.multiplyExact(biomeX, 4), y = Math.multiplyExact(biomeY, 4), z = Math.multiplyExact(biomeZ, 4);
        var extension = VerticalTerrainGeneration.extensionBiome(context, x, y, z, biomes);
        if (extension != null) return extension;
        var generator = context.generator();
        if (generator.nativeStratum().physicalBand(context.frame().verticalOrigin(), y, Math.addExact(y, 1)).isEmpty())
            return biomes.entryOf(BiomeKeys.THE_VOID);
        return context.call(() -> context.withPhysicalY(() -> {
            if (nativeSampler == null) nativeSampler = generator.noise(context).getMultiNoiseSampler();
            return generator.getBiomeSource().getBiome(biomeX, biomeY, biomeZ, nativeSampler);
        }));
    }

    Pair<BlockPos, RegistryEntry<Biome>> locate(BlockPos origin, int radius, int horizontalInterval, int verticalInterval,
            Predicate<RegistryEntry<Biome>> predicate, WorldView view) {
        // Retain vanilla's spiral, vertical encounter order and predicate handling. Its initial
        // biome-set filter must also see extensions and void, including for custom fixed sources.
        var query = new BiomeSource() {
            @Override protected Codec<? extends BiomeSource> getCodec() {
                throw new UnsupportedOperationException("Captured runtime biome queries are not serialized");
            }
            @Override protected Stream<RegistryEntry<Biome>> biomeStream() {
                return Stream.concat(context.generator().getBiomeSource().getBiomes().stream(), extraBiomes()).distinct();
            }
            @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler ignored) {
                return sample(x, y, z);
            }
        };
        return query.locateBiome(origin, radius, horizontalInterval, verticalInterval, predicate, null, view);
    }

    private Stream<RegistryEntry<Biome>> extraBiomes() {
        var profile = context.generator().verticalProfile();
        Stream<RegistryKey<Biome>> extension = profile == VerticalTerrain.Profile.END || profile == VerticalTerrain.Profile.NATIVE ? Stream.empty()
                : profile == VerticalTerrain.Profile.NETHER
                ? Stream.of(BiomeKeys.BASALT_DELTAS, BiomeKeys.SOUL_SAND_VALLEY, BiomeKeys.NETHER_WASTES)
                : Stream.of(BiomeKeys.LUSH_CAVES, BiomeKeys.DRIPSTONE_CAVES, BiomeKeys.DEEP_DARK);
        if (profile == VerticalTerrain.Profile.AMPLIFIED)
            extension = Stream.concat(extension, Stream.of(BiomeKeys.GROVE, BiomeKeys.TAIGA, BiomeKeys.FOREST,
                    BiomeKeys.BIRCH_FOREST, BiomeKeys.MEADOW, BiomeKeys.PLAINS, BiomeKeys.MUSHROOM_FIELDS));
        return Stream.concat(Stream.of(BiomeKeys.THE_VOID), extension).map(biomes::entryOf);
    }
}
