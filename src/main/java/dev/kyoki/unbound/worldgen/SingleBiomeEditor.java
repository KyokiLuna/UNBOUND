package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.gameplay.UnboundPresets;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.WorldPreset;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Only the creation screen edits the paired preset. Saved dimension decoding never passes through here. */
public final class SingleBiomeEditor {
    private static final RegistryKey<DimensionOptions> PLAYED =
            RegistryKey.of(RegistryKeys.DIMENSION, new Identifier("unbound:overworld"));

    private SingleBiomeEditor() { }

    private static LogicalChunkGenerator played(Registry<DimensionOptions> dimensions) {
        var target = dimensions.get(PLAYED);
        var primary = dimensions.get(DimensionOptions.OVERWORLD);
        if (target != null && target.chunkGenerator() instanceof LogicalChunkGenerator generator
                && generator.preset().equals("single_biome_surface")
                && generator.getBiomeSource().getClass() == FixedBiomeSource.class
                && primary != null && UnboundPresets.isBootstrap(primary.chunkGenerator())) return generator;
        return null;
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
            // The source is frozen and may still back another creation screen or a cancelled edit.
            var source = holder.dimensions();
            var copy = new SimpleRegistry<>(RegistryKeys.DIMENSION, source.getLifecycle());
            source.streamEntries().forEach(entry -> {
                var old = entry.value();
                var value = entry.matchesKey(PLAYED) ? new DimensionOptions(old.dimensionTypeEntry(), updated) : old;
                copy.add(entry.registryKey(), value, source.getEntryLifecycle(old));
            });
            return new DimensionOptionsRegistryHolder(copy.freeze());
        };
    }
}
