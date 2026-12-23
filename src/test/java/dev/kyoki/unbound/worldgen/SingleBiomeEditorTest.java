package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.UnboundPresets;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screen.CustomizeBuffetLevelScreen;
import net.minecraft.client.gui.screen.world.LevelScreenProvider;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.ServerDynamicRegistryType;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.resource.DefaultResourcePackBuilder;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.WorldGenSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SingleBiomeEditorTest {
    private static RegistryKey<DimensionOptions> targetKey;
    private static GeneratorOptionsHolder fresh;
    private static Registry<Biome> biomes;

    @BeforeAll static void load(@TempDir Path custom) throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        targetKey = RegistryKey.of(RegistryKeys.DIMENSION, new Identifier("unbound:overworld"));
        if (!Registries.CHUNK_GENERATOR.containsId(new Identifier("unbound:logical")))
            Registry.register(Registries.CHUNK_GENERATOR, new Identifier("unbound:logical"), LogicalChunkGenerator.CODEC);
        var vanilla = new DefaultResourcePackBuilder().withNamespaces("minecraft").withDefaultPaths().build();
        var root = Path.of("build/resources/main");
        var external = custom.resolve("data/archipelago/worldgen/biome/basalt/shore.json");
        Files.createDirectories(external.getParent());
        Files.copy(root.resolve("data/unbound/worldgen/biome/preset_bootstrap.json"), external);
        var unbound = new DirectoryResourcePack("unbound", root, false);
        var extra = new DirectoryResourcePack("archipelago", custom, false);
        try (var packs = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA, List.of(vanilla, unbound, extra))) {
            var base = ServerDynamicRegistryType.createCombinedDynamicRegistries();
            var loaded = RegistryLoader.load(packs, base.getCombinedRegistryManager(), RegistryLoader.DYNAMIC_REGISTRIES);
            var combined = base.with(ServerDynamicRegistryType.WORLDGEN, loaded);
            var dimensions = RegistryLoader.load(packs, combined.getCombinedRegistryManager(),
                    RegistryLoader.DIMENSION_REGISTRIES).get(RegistryKeys.DIMENSION);
            var preset = loaded.get(RegistryKeys.WORLD_PRESET).getOrThrow(WorldPresets.SINGLE_BIOME_SURFACE);
            fresh = new GeneratorOptionsHolder(null, dimensions, preset.createDimensionsRegistryHolder(), combined, null, null);
            biomes = loaded.get(RegistryKeys.BIOME);
        }
    }

    private static GeneratorOptionsHolder edit(GeneratorOptionsHolder before, RegistryKey<Biome> key) throws Exception {
        var method = LevelScreenProvider.class.getDeclaredMethod("createModifier", RegistryEntry.class);
        method.setAccessible(true);
        return before.apply((GeneratorOptionsHolder.RegistryAwareModifier)method.invoke(null, biomes.entryOf(key)));
    }

    private static RegistryEntry<?> displayed(GeneratorOptionsHolder options) throws Exception {
        var screen = new CustomizeBuffetLevelScreen(null, options, entry -> {});
        var field = CustomizeBuffetLevelScreen.class.getDeclaredField("biome");
        field.setAccessible(true);
        return (RegistryEntry<?>)field.get(screen);
    }

    private static LogicalChunkGenerator target(DimensionOptionsRegistryHolder holder) {
        return assertInstanceOf(LogicalChunkGenerator.class, holder.dimensions().getOrThrow(targetKey).chunkGenerator());
    }

    @Test void actualModifierChangesThePlayedGeneratorAndSurvivesSaveWithoutEditingTheTemplate() throws Exception {
        var desert = edit(fresh, BiomeKeys.DESERT);
        var edited = edit(desert, BiomeKeys.TAIGA);
        var holder = edited.selectedDimensions();
        assertEquals(List.of(biomes.entryOf(BiomeKeys.TAIGA)), target(holder).extensionBiomes(biomes));
        assertEquals(List.of(biomes.entryOf(BiomeKeys.DESERT)), target(desert.selectedDimensions()).extensionBiomes(biomes));
        assertEquals(List.of(biomes.entryOf(BiomeKeys.PLAINS)), target(fresh.selectedDimensions()).extensionBiomes(biomes));
        assertSame(fresh.selectedDimensions().getChunkGenerator(), holder.getChunkGenerator());
        assertTrue(UnboundPresets.isBootstrap(holder.getChunkGenerator()));
        var original = fresh.selectedDimensions().dimensions();
        assertEquals(original.getKeys(), holder.dimensions().getKeys());
        for (var key : original.getKeys()) {
            var before = original.getOrThrow(key);
            var after = holder.dimensions().getOrThrow(key);
            if (key != targetKey) assertSame(before, after);
            assertSame(before.dimensionTypeEntry(), after.dimensionTypeEntry());
            assertEquals(original.getRawId(before), holder.dimensions().getRawId(after));
            assertSame(original.getEntryLifecycle(before), holder.dimensions().getEntryLifecycle(after));
        }
        var merged = new DimensionOptionsRegistryHolder(holder.toConfig(edited.dimensionOptionsRegistry()).dimensions());
        var codec = DimensionOptionsRegistryHolder.CODEC.codec();
        var ops = RegistryOps.of(JsonOps.INSTANCE, edited.getCombinedRegistryManager());
        var data = codec.encodeStart(ops, merged).result().orElseThrow();
        var saved = target(codec.parse(ops, data).result().orElseThrow());
        assertEquals(targetKey.getValue(), saved.logicalDimension());
        assertEquals("single_biome_surface", saved.preset());
        assertEquals(CoordinateIdentity.COMPACT_NUMERIC, saved.coordinateIdentity());
        assertTrue(saved.checkOreHosts());
        assertEquals(List.of(biomes.entryOf(BiomeKeys.TAIGA)), saved.extensionBiomes(biomes));
        assertSame(biomes.entryOf(BiomeKeys.TAIGA), saved.getBiomeSource().getBiome(1, 4, -5, null));
    }

    @Test void recreateFindsTheSavedPresetAndCanEditACopyWithoutChangingTheSource(@TempDir Path root) throws Exception {
        var key = RegistryKey.of(RegistryKeys.BIOME, new Identifier("archipelago:basalt/shore"));
        var editor = edit(fresh, key);
        var merged = editor.selectedDimensions().toConfig(editor.dimensionOptionsRegistry()).dimensions();
        var ops = RegistryOps.of(NbtOps.INSTANCE, editor.getCombinedRegistryManager());
        var saved = WorldGenSettings.encode(ops, new GeneratorOptions(-781615L, true, false),
                new DimensionOptionsRegistryHolder(merged)).result().orElseThrow();
        var file = root.resolve("settings.dat");
        NbtIo.writeCompressed((NbtCompound)saved, file.toFile());
        var original = Files.readAllBytes(file);
        var restored = WorldGenSettings.CODEC.parse(ops, NbtIo.readCompressed(file.toFile())).result().orElseThrow();
        var holder = restored.dimensionOptionsRegistryHolder();
        assertEquals(-781615L, restored.generatorOptions().getSeed());
        assertEquals(Optional.of(WorldPresets.SINGLE_BIOME_SURFACE), WorldPresets.getWorldPreset(holder.dimensions()));
        var copy = fresh.with(restored.generatorOptions(), holder);
        assertSame(biomes.entryOf(key), displayed(copy));
        assertSame(biomes.entryOf(BiomeKeys.TAIGA), displayed(edit(copy, BiomeKeys.TAIGA)));
        assertSame(biomes.entryOf(key), displayed(copy));
        assertArrayEquals(original, Files.readAllBytes(file));
        assertTrue(WorldPresets.getWorldPreset(targetlessRegistry()).isEmpty());
    }

    private static Registry<DimensionOptions> targetlessRegistry() {
        var dimensions = fresh.selectedDimensions().dimensions();
        var only = new net.minecraft.registry.SimpleRegistry<>(RegistryKeys.DIMENSION, dimensions.getLifecycle());
        var primary = dimensions.getOrThrow(DimensionOptions.OVERWORLD);
        only.add(DimensionOptions.OVERWORLD, primary, dimensions.getEntryLifecycle(primary));
        return only.freeze();
    }

    @Test void chooserReadsThePlayedBiomeOnOpenAndReopen() throws Exception {
        Class.forName("net.minecraft.client.gui.screen.CustomizeBuffetLevelScreen$BuffetBiomesListWidget");
        assertSame(biomes.entryOf(BiomeKeys.PLAINS), displayed(fresh));
        assertSame(biomes.entryOf(BiomeKeys.DESERT), displayed(edit(fresh, BiomeKeys.DESERT)));
    }

    @Test void customBiomeIsSelectableAndOnlyTheStartupEntryIsHidden() throws Exception {
        var key = RegistryKey.of(RegistryKeys.BIOME, new Identifier("archipelago:basalt/shore"));
        var internal = RegistryKey.of(RegistryKeys.BIOME, UnboundPresets.BOOTSTRAP_BIOME);
        var choices = SingleBiomeEditor.choices(biomes.streamEntries()).toList();
        assertEquals(biomes.size() - 1, choices.size());
        assertFalse(choices.contains(biomes.entryOf(internal)));
        assertTrue(choices.contains(biomes.entryOf(key)));
        assertThrows(IllegalArgumentException.class, () -> edit(fresh, internal));
        var edited = edit(fresh, key);
        assertSame(biomes.entryOf(key), displayed(edited));
        var generator = target(edited.selectedDimensions());
        generator.initializeSampling(edited.getCombinedRegistryManager().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 11);
        var frame = FrameState.zero(new SpaceId(targetKey.getValue().toString()));
        var query = new LogicalBiomeQueries(generator.context(frame), biomes);
        assertSame(biomes.entryOf(key), query.sample(0, 16, 0));
        assertSame(biomes.entryOf(key), query.sample(-4, -32, 7));
    }

    @Test void unrelatedPresetsKeepVanillaModifierBehavior() throws Exception {
        var presets = fresh.getCombinedRegistryManager().get(RegistryKeys.WORLD_PRESET);
        for (var key : List.of(WorldPresets.DEFAULT, WorldPresets.FLAT, WorldPresets.DEBUG_ALL_BLOCK_STATES,
                WorldPresets.AMPLIFIED, WorldPresets.LARGE_BIOMES)) {
            var other = fresh.with(fresh.generatorOptions(), presets.getOrThrow(key).createDimensionsRegistryHolder());
            var edited = edit(other, BiomeKeys.SAVANNA);
            assertSame(target(other.selectedDimensions()), target(edited.selectedDimensions()));
            assertSame(biomes.entryOf(BiomeKeys.SAVANNA), displayed(edited));
        }
    }
}
