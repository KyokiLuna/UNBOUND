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
    // Only automatic enrollment has a durable owner to validate a mutable tag against.
    private final RegistryEntryList.Named<Biome> tag;

    private LogicalCheckerboardSource(List<RegistryEntry<Biome>> entries, int scale, RegistryEntryList.Named<Biome> tag) {
        super(RegistryEntryList.of(entries), scale);
        this.entries = entries;
        this.scale = scale;
        this.tag = tag;
    }

    static LogicalCheckerboardSource snapshot(BiomeSource source, boolean automatic) {
        if (source.getClass() != CheckerboardBiomeSource.class) return null;
        var authored = (Authored)source;
        var ordered = authored.unbound$orderedBiomes();
        int scale = authored.unbound$scale();
        var named = ordered instanceof RegistryEntryList.Named<Biome> list ? list : null;
        if (ordered.getTagKey().isPresent() && (!automatic || named == null)) return null;
        if (scale < 0 || scale > 62 || ordered.size() == 0) return null;
        var entries = ordered.stream().toList();
        if (entries.stream().anyMatch(entry -> entry.getKey().isEmpty() || entry.matchesKey(BiomeKeys.THE_VOID)))
            return null;
        var board = new LogicalCheckerboardSource(entries, scale, named);
        return board.tagChanged() ? null : board;
    }

    String policy() {
        var result = tag == null ? new StringBuilder("checkerboard_v1 ").append(scale)
                : new StringBuilder("checkerboard_tag_v1 ").append(scale).append(" #").append(tag.getTag().id());
        for (var entry : entries) result.append(' ').append(entry.getKey().orElseThrow().getValue());
        return result.toString();
    }

    boolean tagChanged() {
        if (tag == null) return false;
        // SimpleRegistry.populateTags can leave a deleted tag's forward list intact.
        if (entries.size() != tag.size()) return true;
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            if (tag.get(i) != entry || !entry.isIn(tag.getTag())) return true;
        }
        return false;
    }

    static void checkReload(net.minecraft.server.MinecraftServer server) {
        for (var world : server.getWorlds()) {
            if (world.getChunkManager().getChunkGenerator().getBiomeSource() instanceof LogicalCheckerboardSource board
                    && board.tagChanged())
                dev.kyoki.unbound.Unbound.LOGGER.error(
                        "UNBOUND {} keeps its original checkerboard. Restore the saved order of #{} before reopening.",
                        world.getRegistryKey().getValue(), board.tag.getTag().id());
        }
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
