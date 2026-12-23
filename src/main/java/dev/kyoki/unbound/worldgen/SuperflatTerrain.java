package dev.kyoki.unbound.worldgen;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** A private native flat generator for the canonical source band of an explicitly edited preset. */
public final class SuperflatTerrain {
    private static final String FIELD = "superflat";
    private static final String VERSION = "layers_v1";
    static final MapCodec<Optional<SuperflatTerrain>> CODEC = new MapCodec<>() {
        @Override public <T> Stream<T> keys(DynamicOps<T> ops) { return Stream.of(ops.createString(FIELD)); }

        @Override public <T> DataResult<Optional<SuperflatTerrain>> decode(DynamicOps<T> ops, MapLike<T> input) {
            T encoded = input.get(FIELD);
            if (encoded == null) return DataResult.success(Optional.empty());
            return ops.getMap(encoded).flatMap(map -> {
                T version = map.get("version"), settings = map.get("settings");
                if (!ops.createString(VERSION).equals(version) || settings == null)
                    return DataResult.error(() -> "Unsupported or incomplete Superflat definition");
                // Vanilla defaults malformed fields to plains, air or disabled features. Persist only
                // its complete canonical output so missing registry entries cannot change a saved world.
                return FlatChunkGeneratorConfig.CODEC.parse(ops, settings).flatMap(config ->
                        FlatChunkGeneratorConfig.CODEC.encodeStart(ops, config).flatMap(roundTrip ->
                                settings.equals(roundTrip) ? DataResult.success(Optional.of(new SuperflatTerrain(config)))
                                        : DataResult.error(() -> "Superflat settings changed on decode")));
            });
        }

        @Override public <T> RecordBuilder<T> encode(Optional<SuperflatTerrain> flat, DynamicOps<T> ops, RecordBuilder<T> out) {
            if (flat.isEmpty()) return out;
            var settings = FlatChunkGeneratorConfig.CODEC.encodeStart(ops, flat.get().nativeGenerator.getConfig());
            return out.add(FIELD, ops.mapBuilder().add("version", ops.createString(VERSION))
                    .add("settings", settings).build(ops.empty()));
        }
    };

    final FlatChunkGenerator nativeGenerator;
    private final GenerationSettings features;

    private SuperflatTerrain(FlatChunkGeneratorConfig config) {
        nativeGenerator = new FlatChunkGenerator(copy(config));
        // Vanilla moves non-motion-blocking layers into FILL_LAYER features, mutating layerBlocks.
        // Do this once, before publishing the generator to any workers, never on the screen's config.
        features = nativeGenerator.getGenerationSettings(config.getBiome());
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
        var terrain = new SuperflatTerrain(selection.getConfig());
        var updated = new LogicalChunkGenerator(new FixedBiomeSource(selection.getConfig().getBiome()), prior.settings(),
                prior.logicalDimension(), prior.preset(), prior.pagedSections(), prior.coordinateIdentity(),
                false, prior.checkOreHosts(), false, Optional.of(terrain));
        return PresetOverworld.replace(holder, updated);
    }
}
