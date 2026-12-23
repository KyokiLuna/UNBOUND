package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.CheckerboardGrid;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.util.List;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.CheckerboardBiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;

/** The ordered array, including repeated entries, determines a checkerboard's identity. */
public final class LogicalCheckerboardSource extends CheckerboardBiomeSource {
    public interface Authored {
        RegistryEntryList<Biome> unbound$orderedBiomes();
        int unbound$scale();
    }

    private final List<RegistryEntry<Biome>> entries;
    private final int scale;

    private LogicalCheckerboardSource(List<RegistryEntry<Biome>> entries, int scale) {
        super(RegistryEntryList.of(entries), scale);
        this.entries = entries;
        this.scale = scale;
    }

    static LogicalCheckerboardSource adapt(BiomeSource source) {
        if (source.getClass() != CheckerboardBiomeSource.class) return null;
        var authored = (Authored)source;
        var ordered = authored.unbound$orderedBiomes();
        int scale = authored.unbound$scale();
        if (scale < 0 || scale > 62 || ordered.getTagKey().isPresent() || ordered.size() == 0) return null;
        var entries = ordered.stream().toList();
        if (entries.stream().anyMatch(entry -> entry.getKey().isEmpty() || entry.matchesKey(BiomeKeys.THE_VOID)))
            return null;
        return new LogicalCheckerboardSource(entries, scale);
    }

    String policy() {
        var result = new StringBuilder("checkerboard_v1 ").append(scale);
        for (var entry : entries) result.append(' ').append(entry.getKey().orElseThrow().getValue());
        return result.toString();
    }

    List<RegistryEntry<Biome>> distinctBiomes() { return entries.stream().distinct().toList(); }

    CheckerboardGrid grid(SimulationOrigin origin) { return new CheckerboardGrid(origin, scale, entries.size()); }

    RegistryEntry<Biome> sample(GenerationContext context, int quartX, int quartZ) {
        return entries.get(context.checkerboard().index(quartX, quartZ));
    }

    @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler noise) {
        var context = GenerationContext.current();
        if (context == null || context.generator().getBiomeSource() != this) return super.getBiome(x, y, z, noise);
        return sample(context, x, z);
    }
}
