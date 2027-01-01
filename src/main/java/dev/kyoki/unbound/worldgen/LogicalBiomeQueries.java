package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.registry.Registry;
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
        var generator = context.generator();
        // Only versioned column sources have a proven common native/extension rule.
        // Use the captured frame directly. A lookup must not replace another frame's router.
        if (generator.authoredColumnBiomes())
            return context.hasColumnBiome(y) ? generator.authoredBiome(context, biomeX, biomeZ)
                    : biomes.entryOf(BiomeKeys.THE_VOID);
        var extension = VerticalTerrainGeneration.extensionBiome(context, x, y, z, biomes);
        if (extension != null) return extension;
        if (!context.hasNativeBand(y, Math.addExact(y, 1)))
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
        return Stream.concat(Stream.of(biomes.entryOf(BiomeKeys.THE_VOID)),
                context.generator().extensionBiomes(biomes).stream());
    }
}
