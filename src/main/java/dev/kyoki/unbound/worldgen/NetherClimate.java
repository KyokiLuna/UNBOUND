package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.List;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;

/** The registered Nether hypercubes, in source order. Never retain a query or a search-tree cursor. */
public final class NetherClimate {
    public interface Access {
        MultiNoiseUtil.Entries<RegistryEntry<Biome>> unbound$netherEntries();
    }

    private final MultiNoiseUtil.Entries<RegistryEntry<Biome>> entries;
    private final List<RegistryKey<Biome>> keys;

    static NetherClimate capture(BiomeSource source) {
        if (!(source instanceof MultiNoiseBiomeSource noise)
                || !noise.matchesInstance(MultiNoiseBiomeSourceParameterLists.NETHER))
            throw new IllegalArgumentException("Nether extension climate needs a registered Nether preset or an authored biome policy");
        return new NetherClimate(((Access)noise).unbound$netherEntries());
    }

    private NetherClimate(MultiNoiseUtil.Entries<RegistryEntry<Biome>> entries) {
        this.entries = entries;
        keys = entries.getEntries().stream().map(e -> e.getSecond().getKey().orElseThrow(
                () -> new IllegalArgumentException("Unregistered Nether climate biome"))).distinct().toList();
        // The extension sampler supplies the two active channels of the Nether router.
        for (var entry : entries.getEntries()) {
            var cube = entry.getFirst();
            if (cube.continentalness().getDistance(0) != 0 || cube.erosion().getDistance(0) != 0
                    || cube.depth().getDistance(0) != 0 || cube.weirdness().getDistance(0) != 0)
                throw new IllegalArgumentException("Nether extension climate requires an adapter for extra channels");
        }
    }

    List<RegistryEntry<Biome>> biomes(Registry<Biome> registry) {
        return keys.stream().<RegistryEntry<Biome>>map(registry::entryOf).toList();
    }

    RegistryKey<Biome> biome(VerticalTerrain.Context terrain, int x, int y, int z) {
        var climate = terrain.netherClimate(x & ~3, y & ~3, z & ~3);
        var point = MultiNoiseUtil.createNoiseValuePoint(climate.temperature(), climate.humidity(), 0, 0, 0, 0);
        // The native linear lookup keeps the first minimum. The tree can prefer a previous
        // query on the same thread at a tie, which would make a seam depend on worker order.
        return entries.getValueSimple(point).getKey().orElseThrow();
    }
}
