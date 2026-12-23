package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.gameplay.UnboundPresets;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;

/** Bundled world editors must leave the startup generator and the shared registry template alone. */
final class PresetOverworld {
    private static final RegistryKey<DimensionOptions> PLAYED =
            RegistryKey.of(RegistryKeys.DIMENSION, new Identifier("unbound:overworld"));

    private PresetOverworld() { }

    static LogicalChunkGenerator played(Registry<DimensionOptions> dimensions, String preset) {
        var target = dimensions.get(PLAYED);
        var primary = dimensions.get(DimensionOptions.OVERWORLD);
        if (target != null && target.chunkGenerator() instanceof LogicalChunkGenerator generator
                && generator.preset().equals(preset)
                && generator.getBiomeSource().getClass() == FixedBiomeSource.class
                && primary != null && UnboundPresets.isBootstrap(primary.chunkGenerator())) return generator;
        return null;
    }

    static DimensionOptionsRegistryHolder replace(DimensionOptionsRegistryHolder holder, LogicalChunkGenerator updated) {
        var source = holder.dimensions();
        var copy = new SimpleRegistry<>(RegistryKeys.DIMENSION, source.getLifecycle());
        source.streamEntries().forEach(entry -> {
            var old = entry.value();
            var value = entry.matchesKey(PLAYED) ? new DimensionOptions(old.dimensionTypeEntry(), updated) : old;
            copy.add(entry.registryKey(), value, source.getEntryLifecycle(old));
        });
        return new DimensionOptionsRegistryHolder(copy.freeze());
    }
}
