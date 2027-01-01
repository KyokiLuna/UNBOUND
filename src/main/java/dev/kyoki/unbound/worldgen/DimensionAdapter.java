package dev.kyoki.unbound.worldgen;

import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.FrameConstants;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;

/** Resolve the authored source once, before storage. Keep the original dimension type and registry entries. */
public final class DimensionAdapter {
    private DimensionAdapter() { }

    public record Selection(LogicalChunkGenerator generator, String policy, String reason) {
        static Selection unsupported(String reason) { return new Selection(null, "", reason); }
    }

    public static Selection select(RegistryKey<World> dimension, DimensionOptions authored,
            DimensionOptions window, DynamicRegistryManager manager) {
        if (authored.chunkGenerator() instanceof FlatChunkGenerator flat) {
            if (dimension == World.OVERWORLD || dimension == World.NETHER || dimension == World.END)
                return Selection.unsupported("native primary dimension requires the startup or portal hand-off");
            if (flat.getClass() != FlatChunkGenerator.class)
                return Selection.unsupported("custom flat generator requires a behavior adapter");
            return SuperflatTerrain.select(dimension.getValue(), authored, window, manager, flat);
        }
        return noise(dimension.getValue(), window);
    }

    private static Selection noise(Identifier dimension, DimensionOptions options) {
        if (!(options.chunkGenerator() instanceof NoiseChunkGenerator noise) || noise.getClass() != NoiseChunkGenerator.class)
            return Selection.unsupported("generator has no compatible noise adapter");
        var type = options.dimensionTypeEntry().value();
        if (type.minY() != -FrameConstants.Y_WINDOW_HALF_BLOCKS || type.height() != 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS)
            return Selection.unsupported("native height needs a matching logical window");
        var settings = noise.getSettings();
        boolean surface = settings.matchesKey(ChunkGeneratorSettings.OVERWORLD)
                || settings.matchesKey(ChunkGeneratorSettings.LARGE_BIOMES);
        boolean amplified = settings.matchesKey(ChunkGeneratorSettings.AMPLIFIED);
        boolean nether = settings.matchesKey(ChunkGeneratorSettings.NETHER);
        boolean end = settings.matchesKey(ChunkGeneratorSettings.END);
        if (!surface && !amplified && !nether && !end)
            return Selection.unsupported("unrecognized noise settings");
        var shape = settings.value().generationShapeConfig();
        if (shape.minimumY() != (nether || end ? 0 : -64) || shape.height() != (nether || end ? 128 : 384)
                || shape.horizontalSize() != (end ? 2 : 1) || shape.verticalSize() != (end ? 1 : 2))
            return Selection.unsupported("noise shape differs from the supported source band");

        var source = noise.getBiomeSource();
        String biomePolicy;
        boolean fixed = source.getClass() == FixedBiomeSource.class;
        var checker = LogicalCheckerboardSource.snapshot(source, true);
        String preset = "";
        if (fixed) {
            var biome = ((FixedBiomeSource)source).getBiomeForNoiseGen(0, 0, 0);
            if (biome.getKey().isEmpty() || biome.matchesKey(BiomeKeys.THE_VOID))
                return Selection.unsupported("unregistered or void fixed biome");
            biomePolicy = "fixed_v1 " + biome.getKey().orElseThrow().getValue();
        } else if (checker != null) {
            biomePolicy = checker.policy();
            source = checker; // Generate from the very same snapshot recorded in the storage owner.
        } else if (source instanceof net.minecraft.world.biome.source.CheckerboardBiomeSource) {
            return Selection.unsupported("checkerboard needs a nonempty resolved list of registered non-void biomes and a supported scale");
        } else if (source.getClass() == MultiNoiseBiomeSource.class && !end
                && ((MultiNoiseBiomeSource)source).matchesInstance(nether
                        ? MultiNoiseBiomeSourceParameterLists.NETHER : MultiNoiseBiomeSourceParameterLists.OVERWORLD)) {
            biomePolicy = nether ? "multi_nether" : "multi_overworld";
            if (settings.matchesKey(ChunkGeneratorSettings.OVERWORLD)) preset = "normal";
        } else if (end && source.getClass() == TheEndBiomeSource.class) {
            biomePolicy = "end";
        } else {
            return Selection.unsupported("no compatible adapter for this noise and biome source combination");
        }
        boolean islands = amplified && (fixed || checker != null);
        boolean endSource = end && (fixed || checker != null);
        var generator = new LogicalChunkGenerator(source, settings, dimension, preset, false,
                CoordinateIdentity.COMPACT_NUMERIC, fixed && !end, true, checker != null && !end,
                java.util.Optional.empty(), islands, endSource);
        var error = generator.islandBiomeError();
        if (error != null) return Selection.unsupported(error);
        if (endSource) biomePolicy = "end_biomes_v1 " + biomePolicy;
        if (islands) biomePolicy = "island_biomes_v1 " + biomePolicy;
        var typeData = DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, type).result();
        if (typeData.isEmpty()) return Selection.unsupported("dimension type cannot be persisted");
        var policy = "noise_v1 " + LogicalChunkGenerator.WORLDGEN_VERSION + " "
                + settings.getKey().orElseThrow().getValue() + " " + biomePolicy + " "
                + options.dimensionTypeEntry().getKey().map(k -> k.getValue().toString()).orElse("inline")
                + "\n" + typeData.get() + "\n";
        return new Selection(generator, policy, "compatible noise and biome source");
    }
}
