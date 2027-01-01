package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.UnboundPresets;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.screen.CustomizeFlatLevelScreen;
import net.minecraft.client.gui.screen.world.LevelScreenProvider;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryOps;
import net.minecraft.server.dedicated.ServerPropertiesHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.FlatLevelGeneratorPresets;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.FillLayerFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SuperflatPresetTest {
    private static final String SETTINGS = """
            {"biome":"minecraft:desert","layers":[{"height":2,"block":"minecraft:granite"},
            {"height":3,"block":"minecraft:sandstone"},{"height":1,"block":"minecraft:water"},
            {"height":1,"block":"minecraft:snow"}],"lakes":true,"features":true,"structure_overrides":[]}
            """;
    private GeneratorOptionsHolder fresh;
    private RegistryKey<DimensionOptions> target;

    @BeforeAll void load(@TempDir Path custom) throws Exception {
        // Identical to the delayed snow from SETTINGS, but supplied by a datapack biome.
        var file = custom.resolve("data/archipelago/worldgen/biome/echo.json");
        Files.createDirectories(file.getParent());
        var biome = JsonParser.parseString(Files.readString(
                Path.of("build/resources/main/data/unbound/worldgen/biome/preset_bootstrap.json"))).getAsJsonObject();
        var features = biome.getAsJsonArray("features");
        for (int i = 0; i < GenerationStep.Feature.TOP_LAYER_MODIFICATION.ordinal(); i++)
            features.add(new com.google.gson.JsonArray());
        features.add(JsonParser.parseString("""
                [{"feature":{"type":"minecraft:fill_layer","config":{"height":6,"state":{"Name":"minecraft:snow"}}},
                  "placement":[]}]
                """));
        Files.writeString(file, biome.toString());
        fresh = PresetEditorFixture.load(custom, "flat");
        target = RegistryKey.of(RegistryKeys.DIMENSION, new Identifier("unbound:overworld"));
    }

    private LogicalChunkGenerator played(DimensionOptionsRegistryHolder holder) {
        return assertInstanceOf(LogicalChunkGenerator.class, holder.dimensions().getOrThrow(target).chunkGenerator());
    }

    private FlatChunkGeneratorConfig screen(GeneratorOptionsHolder holder) {
        var provider = LevelScreenProvider.WORLD_PRESET_TO_SCREEN_PROVIDER.get(Optional.of(WorldPresets.FLAT));
        return ((CustomizeFlatLevelScreen)provider.createEditScreen(null, holder)).getConfig();
    }

    private FlatChunkGeneratorConfig parse(String json) {
        var ops = RegistryOps.of(JsonOps.INSTANCE, fresh.getCombinedRegistryManager());
        return FlatChunkGeneratorConfig.CODEC.parse(ops, JsonParser.parseString(json)).result().orElseThrow();
    }

    private GeneratorOptionsHolder edit(FlatChunkGeneratorConfig input) throws Exception {
        var factory = LevelScreenProvider.class.getDeclaredMethod("createModifier", FlatChunkGeneratorConfig.class);
        factory.setAccessible(true);
        return fresh.apply((GeneratorOptionsHolder.RegistryAwareModifier)factory.invoke(null, input));
    }

    @Test void inlineBiomeFillKeepsItsOwnProvenance() throws Exception {
        var input = parse(SETTINGS.replace("minecraft:desert", "archipelago:echo")
                .replace("\"lakes\":true", "\"lakes\":false"));
        var holder = edit(input).selectedDimensions();
        var codec = DimensionOptionsRegistryHolder.CODEC.codec();
        var ops = RegistryOps.of(JsonOps.INSTANCE, fresh.getCombinedRegistryManager());
        var restored = codec.parse(ops, codec.encodeStart(ops, holder).result().orElseThrow()).result().orElseThrow();
        for (var dimensions : List.of(holder, restored)) {
            var logical = played(dimensions);
            var manager = fresh.getCombinedRegistryManager();
            var sources = logical.extensionBiomes(manager.get(RegistryKeys.BIOME));
            int step = GenerationStep.Feature.TOP_LAYER_MODIFICATION.ordinal();
            var entries = logical.getGenerationSettings(sources.get(0)).getFeatures().get(step);
            assertEquals(2, entries.size());
            assertSame(sources.get(0).value().getGenerationSettings().getFeatures().get(step).get(0), entries.get(0));
            for (var entry : entries) {
                assertTrue(entry.getKey().isEmpty());
                assertTrue(entry.value().placementModifiers().isEmpty());
                var configured = entry.value().feature().value();
                assertSame(Feature.FILL_LAYER, configured.feature());
                var fill = assertInstanceOf(FillLayerFeatureConfig.class, configured.config());
                assertEquals(6, fill.height);
                assertSame(Blocks.SNOW.getDefaultState(), fill.state);
            }
            var plan = ExtensionOreGeneration.discover(logical, sources);
            assertTrue(plan.isEmpty());
            var inventory = ExtensionInventory.capture("unbound:overworld", logical, sources,
                    manager.get(RegistryKeys.PLACED_FEATURE).streamEntries().toList(), plan);
            var slots = inventory.assignments();
            assertEquals(2, slots.size());
            assertNotEquals(slots.get(0).node(), slots.get(1).node());
            assertEquals("missing stable placement key", slots.get(0).reason());
            assertEquals("authored Superflat layer 6 (source band only)", slots.get(1).reason());
        }
    }

    @Test void openingOrCancellingNeverExposesOrMutatesTheStartupGenerator() {
        var config = screen(fresh);
        assertTrue(config.getBiome().matchesKey(BiomeKeys.PLAINS));
        assertEquals(4, config.getLayerBlocks().size());
        config.getLayers().clear();
        config.updateLayerBlocks();
        assertEquals(4, screen(fresh).getLayerBlocks().size());
        assertTrue(UnboundPresets.isBootstrap(fresh.selectedDimensions().getChunkGenerator()));
    }

    @Test void realScreenModifierOnlyChangesThePlayedGeneratorAndOwnsItsLayers() throws Exception {
        var input = parse(SETTINGS);
        var changed = edit(input);
        input.getLayers().clear();
        input.updateLayerBlocks();
        assertTrue(played(changed.selectedDimensions()).getBiomeSource().getBiome(0, 0, 0, null).matchesKey(BiomeKeys.DESERT));
        assertSame(fresh.selectedDimensions().getChunkGenerator(), changed.selectedDimensions().getChunkGenerator());
        var reopened = screen(changed);
        assertEquals(7, reopened.getLayerBlocks().size());
        assertTrue(reopened.getLayerBlocks().get(6).isOf(Blocks.SNOW));
        reopened.getLayers().clear();
        assertEquals(4, screen(changed).getLayers().size());
    }

    @Test void dedicatedSettingsSurviveRegistryMergeAndSave() {
        var properties = new Properties();
        properties.setProperty("level-type", "minecraft:flat");
        properties.setProperty("generator-settings", SETTINGS);
        var manager = fresh.getCombinedRegistryManager();
        var holder = new ServerPropertiesHandler(properties).createDimensionsRegistryHolder(manager);
        assertTrue(UnboundPresets.isBootstrap(holder.getChunkGenerator()));
        var merged = new DimensionOptionsRegistryHolder(holder.toConfig(fresh.dimensionOptionsRegistry()).dimensions());
        var codec = DimensionOptionsRegistryHolder.CODEC.codec();
        var ops = RegistryOps.of(JsonOps.INSTANCE, manager);
        var data = codec.encodeStart(ops, merged).result().orElseThrow();
        var restored = codec.parse(ops, data).result().orElseThrow();
        assertTrue(played(restored).getBiomeSource().getBiome(0, 0, 0, null).matchesKey(BiomeKeys.DESERT));
        assertEquals(Optional.of(WorldPresets.FLAT), WorldPresets.getWorldPreset(restored.dimensions()));
        assertEquals(JsonParser.parseString(SETTINGS), FlatChunkGeneratorConfig.CODEC.encodeStart(ops,
                screen(fresh.with(null, restored))).result().orElseThrow());
    }

    @Test void nativeLayersHeightmapsAndDelayedSnowMatchMinecraftAtDistantOrigins() throws Exception {
        var logical = played(edit(parse(SETTINGS)).selectedDimensions());
        var manager = fresh.getCombinedRegistryManager();
        var biomes = manager.get(RegistryKeys.BIOME);
        var desert = biomes.entryOf(BiomeKeys.DESERT);
        var vanilla = new FlatChunkGenerator(parse(SETTINGS));
        var expected = vanilla.getGenerationSettings(desert);
        var actual = logical.getGenerationSettings(desert);
        assertEquals(expected.getFeatures().size(), actual.getFeatures().size());
        for (int i = 0; i < expected.getFeatures().size(); i++) {
            var a = expected.getFeatures().get(i);
            var b = actual.getFeatures().get(i);
            assertEquals(a.size(), b.size());
            for (int j = 0; j < a.size(); j++) assertEquals(a.get(j).getKey(), b.get(j).getKey());
        }
        var pos = new ChunkPos(-3, 9);
        var band = logical.generationBand();
        var source = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, band, biomes, null);
        var reference = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, band, biomes, null);
        var far = ExactInteger.parse("10^(10^100)");
        var origin = new SimulationOrigin(new SpaceId("unbound:overworld"), far.negate(), far);
        logical.initializeSampling(manager.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 47);
        var context = logical.context(new FrameState(origin, ExactInteger.ZERO));
        vanilla.populateNoise(Runnable::run, Blender.getNoBlending(), null, null, reference).join();
        GenerationRawSource.isolated(() -> context.call(() ->
                logical.populateNoise(Runnable::run, Blender.getNoBlending(), null, null, source).join()));
        var cell = new BlockPos.Mutable();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            for (int y = band.getBottomY(); y < band.getTopY(); y++) {
                cell.set(pos.getStartX() + x, y, pos.getStartZ() + z);
                assertSame(reference.getBlockState(cell), source.getBlockState(cell));
            }
            for (var type : List.of(Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG))
                assertEquals(reference.sampleHeightmap(type, x, z), source.sampleHeightmap(type, x, z));
        }
        assertEquals(vanilla.getSpawnHeight(band), logical.getSpawnHeight(band));
        assertEquals(vanilla.getSeaLevel(), logical.getSeaLevel());
        assertEquals(vanilla.getMinimumY(), logical.getMinimumY());
        assertTrue(source.getBlockState(cell.set(-48, -58, 144)).isAir());
        var settings = actual.getFeatures().get(GenerationStep.Feature.TOP_LAYER_MODIFICATION.ordinal());
        var snow = settings.stream().map(e -> e.value().feature().value().config())
                .filter(FillLayerFeatureConfig.class::isInstance).map(FillLayerFeatureConfig.class::cast)
                .filter(config -> config.state.isOf(Blocks.SNOW)).findFirst().orElseThrow();
        assertEquals(6, snow.height);
        var world = (StructureWorldAccess)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getBottomY" -> source.getBottomY();
                    case "getBlockState" -> source.getBlockState((BlockPos)args[0]);
                    case "setBlockState" -> {
                        source.setBlockState((BlockPos)args[0], (BlockState)args[1], false);
                        yield true;
                    }
                    default -> throw new AssertionError(method);
                });
        assertTrue(Feature.FILL_LAYER.generate(new FeatureContext<>(Optional.empty(), world, logical,
                net.minecraft.util.math.random.Random.create(19), pos.getStartPos(), snow)));
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
            assertTrue(source.getBlockState(cell.set(pos.getStartX() + x, -58, pos.getStartZ() + z)).isOf(Blocks.SNOW));
        for (int page : new int[]{-1, 0, 1}) {
            var shifted = logical.context(new FrameState(origin, ExactInteger.ZERO, page));
            var window = HeightLimitView.create(-512, 1024);
            assertEquals(logical.terrainWindow(shifted.frame(), window.getBottomY(), window.getTopY()),
                    shifted.terrainWindow(window.getBottomY(), window.getTopY()));
            var column = shifted.call(() -> logical.getColumnSample(-48, 144, window, null));
            int bottom = -64 - page * 256;
            assertTrue(column.getState(bottom).isOf(Blocks.GRANITE));
            assertTrue(column.getState(bottom + 4).isOf(Blocks.SANDSTONE));
            assertTrue(column.getState(bottom + 5).isOf(Blocks.WATER));
            assertTrue(column.getState(bottom + 6).isAir());
            assertEquals(bottom + 6, shifted.call(() -> logical.getHeight(-48, 144,
                    Heightmap.Type.WORLD_SURFACE_WG, window, null)).intValue());
        }
    }

    @Test void savedFlatPolicyIsExplicitAndCorruptOrConflictingSettingsCannotBecomeDefaultTerrain() throws Exception {
        var ops = RegistryOps.of(JsonOps.INSTANCE, fresh.getCombinedRegistryManager());
        var codec = LogicalChunkGenerator.CODEC;
        var untouched = codec.encodeStart(ops, played(fresh.selectedDimensions())).result().orElseThrow().getAsJsonObject();
        assertFalse(untouched.has("superflat"));
        var original = played(edit(parse(SETTINGS)).selectedDimensions());
        var nbt = RegistryOps.of(NbtOps.INSTANCE, fresh.getCombinedRegistryManager());
        var saved = codec.encodeStart(nbt, original).result().orElseThrow();
        var reloaded = codec.parse(nbt, saved).result().orElseThrow();
        assertEquals(saved, codec.encodeStart(nbt, reloaded).result().orElseThrow());
        var good = codec.encodeStart(ops, reloaded).result().orElseThrow().getAsJsonObject();
        assertEquals("layers_v1", good.getAsJsonObject("superflat").get("version").getAsString());
        var malformed = good.deepCopy();
        malformed.getAsJsonObject("superflat").addProperty("version", "other");
        assertTrue(codec.parse(ops, malformed).error().isPresent());
        malformed = good.deepCopy();
        malformed.getAsJsonObject("biome_source").addProperty("biome", "minecraft:plains");
        assertTrue(codec.parse(ops, malformed).error().isPresent());
        malformed = good.deepCopy();
        malformed.getAsJsonObject("superflat").getAsJsonObject("settings").getAsJsonArray("layers")
                .get(0).getAsJsonObject().addProperty("block", "missing:gone");
        assertTrue(codec.parse(ops, malformed).error().isPresent());
        malformed = good.deepCopy();
        malformed.addProperty("preset", "normal");
        assertTrue(codec.parse(ops, malformed).error().isPresent());
        malformed = good.deepCopy();
        malformed.addProperty("superflat", 1);
        assertTrue(codec.parse(ops, malformed).error().isPresent());
    }

    @Test void explicitEmptySelectedAndUnrestrictedStructuresMatchVanilla() throws Exception {
        var manager = fresh.getCombinedRegistryManager();
        var structures = manager.getWrapperOrThrow(RegistryKeys.STRUCTURE_SET);
        for (String json : List.of(SETTINGS, SETTINGS.replace("[]", "[\"minecraft:villages\"]"),
                SETTINGS.replace(",\"structure_overrides\":[]", ""))) {
            var selected = played(edit(parse(json)).selectedDimensions());
            var reference = new FlatChunkGenerator(parse(json));
            selected.initializeSampling(manager.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 71);
            var context = selected.context(FrameState.zero(new SpaceId("unbound:overworld")));
            var noise = selected.noise(context);
            var wanted = reference.createStructurePlacementCalculator(structures, noise, 71).getStructureSets();
            assertEquals(wanted, selected.createStructurePlacementCalculator(structures, noise, 71).getStructureSets());
        }
    }

    @Test void allBundledFlatChoicesKeepTheirNativeLayersAndIntentionalVoidOnReload() throws Exception {
        var manager = fresh.getCombinedRegistryManager();
        var presets = manager.get(RegistryKeys.FLAT_LEVEL_GENERATOR_PRESET);
        var ops = RegistryOps.of(NbtOps.INSTANCE, manager);
        var codec = LogicalChunkGenerator.CODEC;
        int checked = 0;
        for (var entry : presets.streamEntries().toList()) {
            var input = entry.value().settings();
            var baseline = FlatChunkGeneratorConfig.CODEC.encodeStart(ops, input).result().orElseThrow();
            var selected = played(edit(input).selectedDimensions());
            var encoded = codec.encodeStart(ops, selected).result().orElseThrow();
            var restored = codec.parse(ops, encoded).result().orElseThrow();
            assertEquals(baseline, FlatChunkGeneratorConfig.CODEC.encodeStart(ops, input).result().orElseThrow());
            assertEquals(encoded, codec.encodeStart(ops, restored).result().orElseThrow());
            var vanilla = new FlatChunkGenerator(FlatChunkGeneratorConfig.CODEC.parse(ops, baseline).result().orElseThrow());
            vanilla.getGenerationSettings(input.getBiome());
            var band = restored.generationBand();
            var reference = vanilla.getColumnSample(3, -5, band, null);
            restored.initializeSampling(manager.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 141);
            var context = restored.context(FrameState.zero(new SpaceId("unbound:overworld")));
            var view = HeightLimitView.create(-128, 448);
            var column = context.call(() -> restored.getColumnSample(3, -5, view, null));
            for (int y = band.getBottomY(); y < band.getTopY(); y++) {
                var nativeState = reference.getState(y);
                assertSame(nativeState.isOf(Blocks.BEDROCK) ? Blocks.DEEPSLATE.getDefaultState() : nativeState,
                        column.getState(y), entry.registryKey().getValue().toString());
            }
            if (input.getBiome().matchesKey(BiomeKeys.THE_VOID)) {
                for (int y = view.getBottomY(); y < view.getTopY(); y++) assertTrue(column.getState(y).isAir(), "void Y=" + y);
            }
            checked++;
        }
        assertEquals(9, checked);
    }

    @Test void voidStartPlatformHasExactlyOneLogicalOwnerEvenWhenPhysicalZeroMoves() throws Exception {
        var manager = fresh.getCombinedRegistryManager();
        var preset = manager.get(RegistryKeys.FLAT_LEVEL_GENERATOR_PRESET).getOrThrow(FlatLevelGeneratorPresets.THE_VOID);
        var logical = played(edit(preset.settings()).selectedDimensions());
        logical.initializeSampling(manager.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 19);
        var zero = FrameState.zero(new SpaceId("unbound:overworld"));
        var baseline = platform(logical, zero, 0, 0);
        assertEquals(33 * 33, baseline.size());
        assertTrue(baseline.get(new BlockPos(8, -61, 8)).isOf(Blocks.COBBLESTONE));
        for (int delta : new int[]{-FrameConstants.SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS}) {
            var frame = new FrameState(zero.origin().shifted(delta, -delta), ExactInteger.ZERO);
            assertTrue(platform(logical, frame, 0, 0).isEmpty());
            assertEquals(baseline, platform(logical, frame, -delta, delta));
        }
        var far = ExactInteger.parse("10^(10^100)");
        var frame = new FrameState(new SimulationOrigin(zero.space(), far, far.negate()), ExactInteger.ZERO);
        assertTrue(platform(logical, frame, 0, 0).isEmpty());
    }

    private Map<BlockPos, BlockState> platform(LogicalChunkGenerator generator, FrameState frame, int x, int z) {
        var writes = new HashMap<BlockPos, BlockState>();
        var world = (StructureWorldAccess)Proxy.newProxyInstance(SuperflatPresetTest.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("setBlockState")) throw new AssertionError(method);
                    var local = ((BlockPos)args[0]).add(-x, 0, -z).toImmutable();
                    assertNull(writes.put(local, (BlockState)args[1]));
                    return true;
                });
        generator.context(frame).run(() -> {
            for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) {
                var start = new BlockPos(x + 16 * a, -64, z + 16 * b);
                assertTrue(Feature.VOID_START_PLATFORM.generate(new FeatureContext<>(Optional.empty(), world, generator,
                        net.minecraft.util.math.random.Random.create(17), start, DefaultFeatureConfig.INSTANCE)));
            }
        });
        return writes;
    }
}
