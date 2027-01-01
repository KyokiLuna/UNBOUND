package dev.kyoki.unbound.worldgen;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import dev.kyoki.unbound.gameplay.UnboundPresets;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.DimensionAdapter.Selection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.FillLayerFeatureConfig;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** A private native flat generator for the canonical source band of a preset or an authored dimension. */
public final class SuperflatTerrain {
    private static final String FIELD = "superflat";
    private static final String VERSION = "layers_v1";
    private static final String DIMENSION = "dimension_v1";
    static final RegistryKey<ChunkGeneratorSettings> FLAT =
            RegistryKey.of(RegistryKeys.CHUNK_GENERATOR_SETTINGS, new Identifier("unbound:flat"));
    static final MapCodec<Optional<SuperflatTerrain>> CODEC = new MapCodec<>() {
        @Override public <T> Stream<T> keys(DynamicOps<T> ops) { return Stream.of(ops.createString(FIELD)); }

        @Override public <T> DataResult<Optional<SuperflatTerrain>> decode(DynamicOps<T> ops, MapLike<T> input) {
            T encoded = input.get(FIELD);
            if (encoded == null) return DataResult.success(Optional.empty());
            return ops.getMap(encoded).flatMap(map -> {
                T version = map.get("version"), settings = map.get("settings");
                T band = map.get("source");
                if (settings == null || !ops.createString(band == null ? VERSION : DIMENSION).equals(version))
                    return DataResult.error(() -> "Unsupported or incomplete Superflat definition");
                // Vanilla defaults malformed fields to plains, air or disabled features. Persist only
                // its complete canonical output so missing registry entries cannot change a saved world.
                return FlatChunkGeneratorConfig.CODEC.parse(ops, settings).flatMap(config ->
                        FlatChunkGeneratorConfig.CODEC.encodeStart(ops, config).flatMap(roundTrip -> {
                            if (!settings.equals(roundTrip)) return DataResult.error(() -> "Superflat settings changed on decode");
                            if (band == null) return DataResult.success(Optional.of(new SuperflatTerrain(config, null)));
                            return GenerationShapeConfig.CODEC.parse(ops, band).flatMap(shape -> {
                                if (shape.height() <= 0 || shape.horizontalSize() != 1 || shape.verticalSize() != 1)
                                    return DataResult.error(() -> "Invalid Superflat source band");
                                return DataResult.success(Optional.of(new SuperflatTerrain(config, shape)));
                            });
                        }));
            });
        }

        @Override public <T> RecordBuilder<T> encode(Optional<SuperflatTerrain> flat, DynamicOps<T> ops, RecordBuilder<T> out) {
            if (flat.isEmpty()) return out;
            var settings = FlatChunkGeneratorConfig.CODEC.encodeStart(ops, flat.get().nativeGenerator.getConfig());
            var band = flat.get().source;
            var record = ops.mapBuilder().add("version", ops.createString(band == null ? VERSION : DIMENSION))
                    .add("settings", settings);
            if (band != null) record = record.add("source", GenerationShapeConfig.CODEC.encodeStart(ops, band));
            return out.add(FIELD, record.build(ops.empty()));
        }
    };

    final FlatChunkGenerator nativeGenerator;
    private final GenerationSettings features;

    // Preset edits use their saved noise band. Native dimensions anchor layers at their authored floor.
    final GenerationShapeConfig source;

    private SuperflatTerrain(FlatChunkGeneratorConfig config, GenerationShapeConfig source) {
        this.source = source;
        nativeGenerator = new FlatChunkGenerator(copy(config));
        // Vanilla moves non-motion-blocking layers into FILL_LAYER features, mutating layerBlocks.
        // Do this once, before publishing the generator to any workers, never on the screen's config.
        features = nativeGenerator.getGenerationSettings(config.getBiome());
    }

    static Selection select(Identifier id, DimensionOptions authored, DimensionOptions window,
            DynamicRegistryManager manager, FlatChunkGenerator flat) {
        var type = window.dimensionTypeEntry().value();
        if (manager == null || type.minY() != -FrameConstants.Y_WINDOW_HALF_BLOCKS
                || type.height() != 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS)
            return Selection.unsupported("flat terrain needs a registered logical window and the world registries");
        if (UnboundPresets.isBootstrap(flat)) return Selection.unsupported("reserved startup biome");
        var config = flat.getConfig();
        var biome = config.getBiome();
        if (biome.getKey().isEmpty() || manager.get(RegistryKeys.BIOME).getEntry(biome.getKey().get()).orElse(null) != biome)
            return Selection.unsupported("flat biome does not belong to this registry lifetime");
        var settings = manager.get(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getEntry(FLAT);
        if (settings.isEmpty()) return Selection.unsupported("missing UNBOUND flat settings");
        var original = authored.dimensionTypeEntry().value();
        var shape = GenerationShapeConfig.create(original.minY(), original.height(), 1, 1);
        var terrain = new SuperflatTerrain(config, shape);
        var generator = new LogicalChunkGenerator(flat.getBiomeSource(), settings.get(), id, "flat", false,
                CoordinateIdentity.COMPACT_NUMERIC, false, true, false, Optional.of(terrain));
        // The codec retains layer order, decoration, lakes and absent versus empty structure overrides.
        // Keep the complete record for exact comparisons on restart, including the original source band.
        var ops = RegistryOps.of(JsonOps.INSTANCE, manager);
        var encoded = LogicalChunkGenerator.CODEC.encodeStart(ops, generator).result();
        var typeData = DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, type).result();
        if (encoded.isEmpty() || typeData.isEmpty()) return Selection.unsupported("flat definition cannot be persisted");
        var policy = "flat_v1 " + LogicalChunkGenerator.WORLDGEN_VERSION + " "
                + window.dimensionTypeEntry().getKey().map(k -> k.getValue().toString()).orElse("inline")
                + "\n" + typeData.get() + "\n" + encoded.get() + "\n";
        return new Selection(generator, policy, "registered flat layers");
    }

    private static FlatChunkGeneratorConfig copy(FlatChunkGeneratorConfig config) {
        // Vanilla with(layers, ...) rebuilds the whole column on every append. Layer objects
        // are immutable. Copy the editable list and rebuild once, including for an empty list.
        var copy = config.with(List.of(), config.getStructureOverrides(), config.getBiome());
        copy.getLayers().addAll(config.getLayers());
        copy.updateLayerBlocks();
        return copy;
    }

    boolean empty() {
        return nativeGenerator.getConfig().getLayers().stream()
                .allMatch(layer -> layer.getThickness() == 0 || layer.getBlockState().isAir());
    }

    /** The one native Void platform spans logical blocks -8 through 24 on both axes. */
    public static boolean projectPlatform(FeatureContext<?> feature) {
        var context = GenerationContext.current();
        if (context == null || context.generator().superflat() == null || context.frame().origin().isZero()
                || feature.getGenerator() != context.generator()) return false;
        var chunk = new ChunkPos(feature.getOrigin());
        var start = EndGenerationAddress.nearOrigin(context.frame().origin(), chunk.getStartX(), chunk.getStartZ(), 16);
        if (start.isEmpty()) return true;
        int centerX = chunk.getStartX() + 8 - start.get().x();
        int centerZ = chunk.getStartZ() + 8 - start.get().z();
        int y = feature.getOrigin().getY() + 3;
        var pos = new BlockPos.Mutable();
        for (int z = Math.max(chunk.getStartZ(), centerZ - 16); z <= Math.min(chunk.getEndZ(), centerZ + 16); z++)
            for (int x = Math.max(chunk.getStartX(), centerX - 16); x <= Math.min(chunk.getEndX(), centerX + 16); x++) {
                var block = x == centerX && z == centerZ ? Blocks.COBBLESTONE : Blocks.STONE;
                feature.getWorld().setBlockState(pos.set(x, y, z), block.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        return true;
    }

    /**
     * Inspect the private generator only when an inventory is requested. Vanilla
     * copies biome entries first, then replaces non-blocking layer cells with
     * null and appends one anonymous FILL_LAYER per cell in ascending order.
     * Require that entire pattern. A biome can supply the very same snow fill.
     */
    Map<RegistryEntry<PlacedFeature>, Integer> delayedLayers(RegistryEntry<Biome> biome) {
        var config = nativeGenerator.getConfig();
        int top = GenerationStep.Feature.TOP_LAYER_MODIFICATION.ordinal();
        if (config.getBiome() != biome || features.getFeatures().size() <= top) return Map.of();
        var slots = features.getFeatures().get(top);
        var blocks = config.getLayerBlocks();
        int delayed = java.util.Collections.frequency(blocks, null);
        if (delayed == 0 || delayed > slots.size()) return Map.of();
        int first = slots.size() - delayed;
        var inherited = biome.value().getGenerationSettings().getFeatures();
        if (first != 0) {
            if (inherited.size() <= top || inherited.get(top).size() != first) return Map.of();
            for (int i = 0; i < first; i++)
                if (slots.get(i) != inherited.get(top).get(i)) return Map.of();
        }
        var layers = new IdentityHashMap<RegistryEntry<PlacedFeature>, Integer>();
        int height = 0, next = first;
        for (var layer : config.getLayers()) {
            for (int n = 0; n < layer.getThickness(); n++, height++) {
                if (height >= blocks.size()) return Map.of();
                if (blocks.get(height) != null) continue;
                var entry = slots.get(next++);
                var placed = entry.value();
                var configured = placed.feature().value();
                if (entry.getKey().isPresent() || placed.feature().getKey().isPresent()
                        || !placed.placementModifiers().isEmpty() || configured.feature() != Feature.FILL_LAYER
                        || !(configured.config() instanceof FillLayerFeatureConfig fill)
                        || fill.height != height || fill.state != layer.getBlockState()) return Map.of();
                if (inherited.size() > top)
                    for (var original : inherited.get(top))
                        if (original == entry || original.value() == placed) return Map.of();
                layers.put(entry, height);
            }
        }
        return height == blocks.size() ? layers : Map.of();
    }

    GenerationSettings features(RegistryEntry<Biome> biome) {
        return biome.equals(nativeGenerator.getConfig().getBiome()) ? features : biome.value().getGenerationSettings();
    }

    public static FlatChunkGeneratorConfig editor(FlatChunkGeneratorConfig original, DynamicRegistryManager manager,
            DimensionOptionsRegistryHolder holder) {
        var prior = PresetOverworld.played(holder.dimensions(), "flat");
        if (prior == null) return original;
        var terrain = prior.superflat();
        if (terrain != null) return copy(terrain.nativeGenerator.getConfig());
        return FlatChunkGeneratorConfig.getDefaultConfig(manager.getWrapperOrThrow(RegistryKeys.BIOME),
                manager.getWrapperOrThrow(RegistryKeys.STRUCTURE_SET), manager.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE));
    }

    public static DimensionOptionsRegistryHolder edit(DimensionOptionsRegistryHolder holder, FlatChunkGenerator selection) {
        var prior = PresetOverworld.played(holder.dimensions(), "flat");
        if (prior == null || selection.getClass() != FlatChunkGenerator.class) return null;
        var terrain = new SuperflatTerrain(selection.getConfig(), null);
        var updated = new LogicalChunkGenerator(new FixedBiomeSource(selection.getConfig().getBiome()), prior.settings(),
                prior.logicalDimension(), prior.preset(), prior.pagedSections(), prior.coordinateIdentity(),
                false, prior.checkOreHosts(), false, Optional.of(terrain));
        return PresetOverworld.replace(holder, updated);
    }
}
