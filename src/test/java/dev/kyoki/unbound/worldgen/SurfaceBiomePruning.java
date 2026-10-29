package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.util.math.ChunkPos;

/** Exact rejection of impossible surface biomes before costly temple height/structure reconstruction. */
final class SurfaceBiomePruning {
    private final MultiNoiseUtil.Entries<RegistryEntry<Biome>> surface;
    private final Map<RegistryEntry<Biome>, List<MultiNoiseUtil.NoiseHypercube>> byBiome;
    private final List<MultiNoiseUtil.NoiseHypercube> valid;

    SurfaceBiomePruning(WorldgenSampling sampling, Predicate<RegistryEntry<Biome>> validBiome) {
        var entries = sampling.lookup.getWrapperOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD).value().getEntries().getEntries();
        var surfaceEntries = entries.stream().filter(entry -> atDepth(entry.getFirst(), 0)).toList();
        assertFalse(surfaceEntries.isEmpty());
        // VanillaBiomeParameters.java:487-489 duplicates EVERY surface entry at depths0 and1.
        // Thus all surface entries acquire the same minimum depth penalty at every Y; their ranking cannot change.
        var all = new java.util.HashSet<>(entries);
        for (var entry : surfaceEntries) {
            var cube = entry.getFirst();
            var depthOne = new MultiNoiseUtil.NoiseHypercube(cube.temperature(), cube.humidity(), cube.continentalness(),
                    cube.erosion(), MultiNoiseUtil.ParameterRange.of(1), cube.weirdness(), cube.offset());
            assertTrue(all.contains(Pair.of(depthOne, entry.getSecond())), "surface depth pairing changed");
        }
        for (var entry : entries) if (validBiome.test(entry.getSecond())) {
            var cube = entry.getFirst();
            assertTrue(atDepth(cube, 0) || atDepth(cube, MultiNoiseUtil.toLong(1)),
                    "pruning only supports biomes with vanilla surface entries");
            var depthZero = new MultiNoiseUtil.NoiseHypercube(cube.temperature(), cube.humidity(), cube.continentalness(),
                    cube.erosion(), MultiNoiseUtil.ParameterRange.of(0), cube.weirdness(), cube.offset());
            assertTrue(all.contains(Pair.of(depthZero, entry.getSecond())), "valid depth1 biome is missing its depth0 counterpart");
        }
        surface = new MultiNoiseUtil.Entries<>(surfaceEntries);
        byBiome = surfaceEntries.stream().collect(Collectors.groupingBy(Pair::getSecond,
                Collectors.mapping(Pair::getFirst, Collectors.toList())));
        valid = surfaceEntries.stream().filter(entry -> validBiome.test(entry.getSecond())).map(Pair::getFirst).toList();
        assertFalse(valid.isEmpty(), "structure valid biomes are absent from the actual surface parameters");
    }

    boolean mayContain(GenerationContext context, NoiseConfig noise, ChunkPos chunk) {
        // Vanilla's five non-depth climate fields are independent of Y; the temple samples this same center column.
        var input = context.call(() -> noise.getMultiNoiseSampler().sample(chunk.getCenterX() >> 2, 0, chunk.getCenterZ() >> 2));
        var point = new MultiNoiseUtil.NoiseValuePoint(input.temperatureNoise(), input.humidityNoise(),
                input.continentalnessNoise(), input.erosionNoise(), 0, input.weirdnessNoise());
        var winner = surface.get(point);
        long best = byBiome.get(winner).stream().mapToLong(cube -> distance(cube, point)).min().orElseThrow();
        // Strict losers can never beat that surface entry at any depth. Preserve every tie for the real structure API.
        return valid.stream().anyMatch(cube -> distance(cube, point) <= best);
    }

    private static boolean atDepth(MultiNoiseUtil.NoiseHypercube cube, long value) {
        return cube.depth().min() == value && cube.depth().max() == value;
    }

    private static long distance(MultiNoiseUtil.NoiseHypercube cube, MultiNoiseUtil.NoiseValuePoint point) {
        // MultiNoiseUtil.NoiseHypercube.getSquaredDistance, source75-76; depth is zero for this surface-only tree.
        return square(cube.temperature().getDistance(point.temperatureNoise())) + square(cube.humidity().getDistance(point.humidityNoise()))
                + square(cube.continentalness().getDistance(point.continentalnessNoise())) + square(cube.erosion().getDistance(point.erosionNoise()))
                + square(cube.weirdness().getDistance(point.weirdnessNoise())) + square(cube.offset());
    }

    private static long square(long value) { return Math.multiplyExact(value, value); }
}
