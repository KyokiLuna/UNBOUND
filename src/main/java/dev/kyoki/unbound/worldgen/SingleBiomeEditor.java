package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.gameplay.UnboundPresets;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.WorldPreset;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Only the creation screen edits the paired preset. Saved dimension decoding never passes through here. */
public final class SingleBiomeEditor {
    private SingleBiomeEditor() { }

    private static LogicalChunkGenerator played(Registry<DimensionOptions> dimensions) {
        return PresetOverworld.played(dimensions, "single_biome_surface");
    }

    public static Optional<RegistryKey<WorldPreset>> recreate(Registry<DimensionOptions> dimensions,
            Optional<RegistryKey<WorldPreset>> vanilla) {
        return vanilla.isEmpty() && played(dimensions) != null ? Optional.of(WorldPresets.SINGLE_BIOME_SURFACE) : vanilla;
    }

    public static ChunkGenerator displayed(DimensionOptionsRegistryHolder holder, ChunkGenerator original) {
        var generator = played(holder.dimensions());
        return generator == null ? original : generator;
    }

    public static Stream<RegistryEntry.Reference<Biome>> choices(Stream<RegistryEntry.Reference<Biome>> entries) {
        return entries.filter(entry -> !entry.registryKey().getValue().equals(UnboundPresets.BOOTSTRAP_BIOME));
    }

    public static GeneratorOptionsHolder.RegistryAwareModifier select(GeneratorOptionsHolder.RegistryAwareModifier vanilla,
            RegistryEntry<Biome> selected) {
        return (manager, holder) -> {
            var prior = played(holder.dimensions());
            if (prior == null) return vanilla.apply(manager, holder);
            var key = selected.getKey().orElseThrow(() -> new IllegalArgumentException("Single biome needs a registry key"));
            if (key.getValue().equals(UnboundPresets.BOOTSTRAP_BIOME))
                throw new IllegalArgumentException("The UNBOUND startup biome cannot be used for terrain");
            var biome = manager.get(RegistryKeys.BIOME).entryOf(key);
            var updated = new LogicalChunkGenerator(new FixedBiomeSource(biome), prior.settings(), prior.logicalDimension(),
                    prior.preset(), prior.pagedSections(), prior.coordinateIdentity(), true, prior.checkOreHosts(), false);
            return PresetOverworld.replace(holder, updated);
        };
    }
}
