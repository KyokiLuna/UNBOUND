package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.BuiltinRegistries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.world.biome.source.CheckerboardBiomeSource;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AutomaticDimensionTest {
    @TempDir Path root;
    private static RegistryWrapper.WrapperLookup registries;
    private static RegistryKey<World> valley;
    private static DimensionOptions plains;

    @BeforeAll static void bootstrap() throws IOException {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        registries = BuiltinRegistries.createWrapperLookup();
        valley = RegistryKey.of(RegistryKeys.WORLD, new Identifier("foreign:blue/valley"));
        plains = fixed(BiomeKeys.PLAINS);
    }

    private static RegistryEntry<DimensionType> type(String profile) throws IOException {
        try (var in = AutomaticDimensionTest.class.getResourceAsStream(
                "/data/unbound/dimension_type/tall_" + profile + ".json")) {
            var json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return RegistryEntry.of(DimensionType.CODEC.parse(JsonOps.INSTANCE, json).result().orElseThrow());
        }
    }

    private static DimensionOptions fixed(RegistryKey<Biome> biome) throws IOException {
        var source = new FixedBiomeSource(registries.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(biome));
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.OVERWORLD);
        return new DimensionOptions(type("overworld"), new NoiseChunkGenerator(source, settings));
    }

    @AfterEach void stop() {
        CanonicalStorageBootstrap.reset();
        FrameRegistry.reset();
    }

    @Test void automaticParentAndChildEnrollInEitherOrderAndReopenIndependently() throws IOException {
        var parent = RegistryKey.of(RegistryKeys.WORLD, new Identifier("foreign:blue"));
        var pos = new ChunkPos(-4, 9);
        for (var first : java.util.List.of(parent, valley)) {
            Path save = root.resolve(first == parent ? "parent-first" : "child-first");
            var other = first == parent ? valley : parent;
            var order = java.util.List.of(first, other, other, first);
            for (int pass = 0; pass < order.size(); pass++) {
                var key = order.get(pass);
                var dir = DimensionType.getSaveDirectory(key, save);
                var options = key == parent ? fixed(BiomeKeys.DESERT) : plains;
                var generator = assertInstanceOf(LogicalChunkGenerator.class,
                        CanonicalStorageBootstrap.beforeEntityStorage(dir, key, options));
                assertEquals(key.getValue(), generator.logicalDimension());
                assertSame(options.chunkGenerator().getBiomeSource(), generator.getBiomeSource());
                try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
                    var saved = store.read(pos);
                    if (pass < 2) {
                        assertNull(saved);
                        var edit = new NbtCompound();
                        edit.putInt("xPos", pos.x);
                        edit.putInt("zPos", pos.z);
                        edit.putString("owner", key.getValue().toString());
                        store.write(pos, edit);
                    } else {
                        assertNotNull(saved);
                        assertEquals(key.getValue().toString(), saved.getString("owner"));
                    }
                }
                stop();
            }
        }
    }

    @Test void freshNativeNoiseGetsExactStorageWithoutChangingTheDatapack() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var runtime = assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
        var original = assertInstanceOf(NoiseChunkGenerator.class, plains.chunkGenerator());
        assertSame(original.getBiomeSource(), runtime.getBiomeSource());
        assertSame(original.getSettings(), runtime.settings());
        assertEquals(valley.getValue(), runtime.logicalDimension());
        assertEquals(CoordinateIdentity.COMPACT_NUMERIC, CoordinateIdentityStorage.open(dir));
        var pos = new ChunkPos(-3, 19);
        for (String kind : new String[]{"entities", "poi", "region"}) {
            try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                assertEquals("foreign:blue/valley", store.captureFrame().space().value());
                if (kind.equals("region")) {
                    var edit = new NbtCompound();
                    edit.putInt("xPos", pos.x);
                    edit.putInt("zPos", pos.z);
                    edit.putString("edit", "survived");
                    store.write(pos, edit);
                }
            }
        }
        stop();
        CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, fixed(BiomeKeys.PLAINS));
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            assertEquals("survived", store.read(pos).getString("edit"));
        }
    }

    private static DimensionOptions alternating(int scale, boolean reverse) {
        var biomes = registries.getWrapperOrThrow(RegistryKeys.BIOME);
        var a = biomes.getOrThrow(BiomeKeys.DESERT);
        var b = biomes.getOrThrow(BiomeKeys.PLAINS);
        var ordered = reverse ? RegistryEntryList.of(a, b, a) : RegistryEntryList.of(a, a, b);
        var source = new CheckerboardBiomeSource(ordered, scale);
        return new DimensionOptions(plains.dimensionTypeEntry(), new NoiseChunkGenerator(source,
                ((NoiseChunkGenerator)plains.chunkGenerator()).getSettings()));
    }

    @Test void automaticEndSourcesPinThePaletteBeforeOpeningStoredChunks() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var biomes = registries.getWrapperOrThrow(RegistryKeys.BIOME);
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.END);
        var high = biomes.getOrThrow(BiomeKeys.END_HIGHLANDS);
        var barrens = biomes.getOrThrow(BiomeKeys.END_BARRENS);
        var type = type("end");
        var fixed = new DimensionOptions(type, new NoiseChunkGenerator(new FixedBiomeSource(high), settings));
        var board = new DimensionOptions(type, new NoiseChunkGenerator(
                new CheckerboardBiomeSource(RegistryEntryList.of(high, barrens, high), 0), settings));
        var reordered = new DimensionOptions(type, new NoiseChunkGenerator(
                new CheckerboardBiomeSource(RegistryEntryList.of(high, high, barrens), 0), settings));
        var single = dev.kyoki.unbound.worldgen.DimensionAdapter.select(valley, fixed, fixed, null);
        assertNotNull(single.generator(), single::reason);
        assertTrue(single.policy().contains("end_biomes_v1 fixed_v1 minecraft:end_highlands"));
        assertInstanceOf(LogicalChunkGenerator.class, CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, board));
        var owner = dir.resolve(UnboundDimensions.OWNER);
        var policy = Files.readString(owner);
        assertTrue(policy.contains("end_biomes_v1 checkerboard_v1 0 minecraft:end_highlands minecraft:end_barrens minecraft:end_highlands"));
        var pos = new ChunkPos(-1, 2);
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            var edit = new NbtCompound();
            edit.putInt("xPos", pos.x);
            edit.putInt("zPos", pos.z);
            edit.putInt("marker", 98);
            store.write(pos, edit);
        }
        stop();
        for (var changed : java.util.List.of(fixed, reordered)) {
            assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, changed));
            assertEquals(policy, Files.readString(owner));
            assertNull(FrameRegistry.existing(dir));
        }
        assertInstanceOf(LogicalChunkGenerator.class, CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, board));
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            assertEquals(98, store.read(pos).getInt("marker"));
        }
    }

    @Test void amplifiedIslandsBindTheAuthoredSourceBeforeStorage() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var biomes = registries.getWrapperOrThrow(RegistryKeys.BIOME);
        var grove = biomes.getOrThrow(BiomeKeys.GROVE);
        var taiga = biomes.getOrThrow(BiomeKeys.TAIGA);
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                .getOrThrow(ChunkGeneratorSettings.AMPLIFIED);
        var type = type("overworld");
        var board = new DimensionOptions(type, new NoiseChunkGenerator(
                new CheckerboardBiomeSource(RegistryEntryList.of(grove, taiga, grove), 1), settings));
        var fixed = new DimensionOptions(type, new NoiseChunkGenerator(new FixedBiomeSource(taiga), settings));
        var desert = biomes.getOrThrow(BiomeKeys.DESERT);
        for (var source : java.util.List.of(new FixedBiomeSource(desert),
                new CheckerboardBiomeSource(RegistryEntryList.of(grove, desert), 1))) {
            var unsupported = new DimensionOptions(type, new NoiseChunkGenerator(source, settings));
            var selection = dev.kyoki.unbound.worldgen.DimensionAdapter.select(valley, unsupported, unsupported, null);
            assertNull(selection.generator());
            assertTrue(selection.reason().contains("minecraft:desert"), selection::reason);
        }
        var single = dev.kyoki.unbound.worldgen.DimensionAdapter.select(valley, fixed, fixed, null);
        assertNotNull(single.generator(), single::reason);
        assertTrue(single.policy().contains("island_biomes_v1 fixed_v1 minecraft:taiga"));
        assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, board));
        var owner = dir.resolve(UnboundDimensions.OWNER);
        var policy = Files.readString(owner);
        assertTrue(policy.contains("island_biomes_v1 checkerboard_v1 1 minecraft:grove minecraft:taiga minecraft:grove"));
        var pos = new ChunkPos(-2, 8);
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            var edit = new NbtCompound();
            edit.putInt("xPos", pos.x);
            edit.putInt("zPos", pos.z);
            edit.putInt("marker", 57);
            store.write(pos, edit);
        }
        stop();
        var reordered = new DimensionOptions(type, new NoiseChunkGenerator(
                new CheckerboardBiomeSource(RegistryEntryList.of(taiga, grove, grove), 1), settings));
        for (var changed : java.util.List.of(reordered, fixed)) {
            assertThrows(IllegalStateException.class, () ->
                    CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, changed));
            assertEquals(policy, Files.readString(owner));
            assertNull(FrameRegistry.existing(dir));
        }
        assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, board));
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            assertEquals(57, store.read(pos).getInt("marker"));
        }
    }

    @Test void alternatingBiomesPreserveOrderRepetitionsAndScaleAcrossReopen() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var authored = alternating(3, false);
        var runtime = assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
        assertNotSame(authored.chunkGenerator().getBiomeSource(), runtime.getBiomeSource());
        var file = dir.resolve(UnboundDimensions.OWNER);
        var policy = Files.readString(file);
        assertTrue(policy.contains("checkerboard_v1 3 minecraft:desert minecraft:desert minecraft:plains"));
        var pos = new ChunkPos(2, -8);
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            var edit = new NbtCompound();
            edit.putInt("xPos", pos.x);
            edit.putInt("zPos", pos.z);
            edit.putInt("marker", 29);
            store.write(pos, edit);
        }
        stop();
        for (var changed : java.util.List.of(alternating(3, true), alternating(4, false))) {
            assertThrows(IllegalStateException.class, () ->
                    CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, changed));
            assertEquals(policy, Files.readString(file));
            assertNull(FrameRegistry.existing(dir));
        }
        assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, alternating(3, false)));
        try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            assertEquals(29, store.read(pos).getInt("marker"));
        }
    }

    @Test void taggedPatternFreezesAtEnrollmentAndChecksTheResolvedOrderBeforeReopening() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var sourceBiomes = registries.getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        for (var key : java.util.List.of(BiomeKeys.PLAINS, BiomeKeys.DESERT, BiomeKeys.THE_VOID))
            Registry.register(registry, key, sourceBiomes.getOrThrow(key).value());
        registry.freeze();
        var tag = TagKey.of(RegistryKeys.BIOME, new Identifier("foreign:patterns/warm"));
        var other = TagKey.of(RegistryKeys.BIOME, new Identifier("foreign:patterns/copy"));
        var list = registry.getOrCreateEntryList(tag);
        var source = new CheckerboardBiomeSource(list, 0);
        var settings = ((NoiseChunkGenerator)plains.chunkGenerator()).getSettings();
        var authored = new DimensionOptions(plains.dimensionTypeEntry(), new NoiseChunkGenerator(source, settings));
        var a = registry.entryOf(BiomeKeys.PLAINS);
        var b = registry.entryOf(BiomeKeys.DESERT);
        // A dimension can decode before the server resolves its biome tags.
        assertSame(authored.chunkGenerator(), CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
        assertFalse(Files.exists(dir));
        stop();
        registry.populateTags(java.util.Map.of(tag, java.util.List.of(a, registry.entryOf(BiomeKeys.THE_VOID))));
        assertSame(authored.chunkGenerator(), CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
        assertFalse(Files.exists(dir));
        stop();
        registry.populateTags(java.util.Map.of(tag, java.util.List.of(a, b)));
        var runtime = assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
        var marker = dir.resolve(UnboundDimensions.OWNER);
        var policy = Files.readString(marker);
        assertTrue(policy.contains("checkerboard_tag_v1 0 #foreign:patterns/warm minecraft:plains minecraft:desert"));
        assertSame(source, authored.chunkGenerator().getBiomeSource());
        assertSame(a, runtime.getBiomeSource().getBiome(0, 0, 0, null));
        registry.populateTags(java.util.Map.of(tag, java.util.List.of(b, a), other, java.util.List.of(a, b)));
        assertSame(b, source.getBiome(0, 0, 0, null));
        assertSame(a, runtime.getBiomeSource().getBiome(0, 0, 0, null));
        assertSame(b, runtime.getBiomeSource().getBiome(-1, 0, 0, null));
        stop();
        var renamed = new CheckerboardBiomeSource(registry.getOrCreateEntryList(other), 0);
        var direct = new CheckerboardBiomeSource(RegistryEntryList.of(a, b), 0);
        for (var changed : java.util.List.of(source, renamed, direct)) {
            var options = new DimensionOptions(plains.dimensionTypeEntry(), new NoiseChunkGenerator(changed, settings));
            assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, options));
            assertEquals(policy, Files.readString(marker));
            assertNull(FrameRegistry.existing(dir));
        }
        registry.populateTags(java.util.Map.of(tag, java.util.List.of(a, b), other, java.util.List.of(a, b)));
        assertInstanceOf(LogicalChunkGenerator.class, CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
        assertEquals(policy, Files.readString(marker));
    }

    @Test void changingTheSourceCannotReinterpretAnEnrolledSave() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
        stop();
        var changed = fixed(BiomeKeys.DESERT);
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, changed));
        assertNull(FrameRegistry.existing(dir));
    }

    @Test void sameSettingsOnAnOldSavePreserveAllNativeStores() throws IOException {
        for (var kind : new String[]{"entities", "poi", "region"}) {
            var dir = DimensionType.getSaveDirectory(valley, root.resolve(kind));
            var file = Files.writeString(Files.createDirectories(dir.resolve(kind)).resolve("r.-1.0.mca"), "old");
            CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
            assertTrue(UnboundStorage.forDirectory(dir.resolve(kind), true).isEmpty());
            assertEquals("old", Files.readString(file));
            try (var contents = Files.list(dir)) {
                assertEquals(java.util.List.of(file.getParent()), contents.toList());
            }
        }
    }

    @Test void stockNoiseFamiliesUseTheirOwnRegistrySettingsAndSources() throws IOException {
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS);
        var lists = registries.getWrapperOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
        for (var key : java.util.List.of(ChunkGeneratorSettings.OVERWORLD, ChunkGeneratorSettings.LARGE_BIOMES,
                ChunkGeneratorSettings.AMPLIFIED, ChunkGeneratorSettings.NETHER, ChunkGeneratorSettings.END)) {
            boolean nether = key.equals(ChunkGeneratorSettings.NETHER);
            boolean end = key.equals(ChunkGeneratorSettings.END);
            var source = end ? TheEndBiomeSource.createVanilla(registries.getWrapperOrThrow(RegistryKeys.BIOME))
                    : MultiNoiseBiomeSource.create(lists.getOrThrow(nether
                            ? MultiNoiseBiomeSourceParameterLists.NETHER : MultiNoiseBiomeSourceParameterLists.OVERWORLD));
            var noise = new NoiseChunkGenerator(source, settings.getOrThrow(key));
            var authored = new DimensionOptions(type(nether ? "nether" : end ? "end" : "overworld"), noise);
            var dir = DimensionType.getSaveDirectory(valley, root.resolve(key.getValue().getPath()));
            var runtime = assertInstanceOf(LogicalChunkGenerator.class,
                    CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
            assertSame(noise.getSettings(), runtime.settings());
            if (!end) assertSame(source, runtime.getBiomeSource());
            else assertEquals(source.getBiomes(), runtime.getBiomeSource().getBiomes());
            assertSame(noise, authored.chunkGenerator());
            assertEquals(CoordinateIdentity.COMPACT_NUMERIC, runtime.coordinateIdentity());
            assertFalse(runtime.pagedSections());
            assertEquals(valley.getValue(), runtime.logicalDimension());
            assertEquals(key.equals(ChunkGeneratorSettings.OVERWORLD) ? "normal" : "", runtime.preset());
        }
    }

    @Test void netherExtensionVersionSurvivesRestartWithoutChangingPreviousOwners() throws IOException {
        var source = new FixedBiomeSource(registries.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.NETHER_WASTES));
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.NETHER);
        var authored = new DimensionOptions(type("nether"), new NoiseChunkGenerator(source, settings));
        var dir = DimensionType.getSaveDirectory(valley, root);
        var file = dir.resolve(UnboundDimensions.OWNER);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored);
        var current = Files.readString(file);
        assertTrue(current.endsWith("extension_v12 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting forests support\ndensity_v1 logical\n"), current);
        stop();
        var forests = current.replace("extension_v12", "extension_v11").replace(" forests support", " forests");
        var twisting = forests.replace("extension_v11 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting forests", "extension_v10 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting");
        var deltas = twisting.replace("extension_v10 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting", "extension_v9 glowstone springs fire mushrooms flora pillars vines fungi deltas");
        var fungi = deltas.replace("extension_v9 glowstone springs fire mushrooms flora pillars vines fungi deltas", "extension_v8 glowstone springs fire mushrooms flora pillars vines fungi");
        var vines = fungi.replace("extension_v8 glowstone springs fire mushrooms flora pillars vines fungi", "extension_v7 glowstone springs fire mushrooms flora pillars vines");
        var pillars = vines.replace("extension_v7 glowstone springs fire mushrooms flora pillars vines", "extension_v6 glowstone springs fire mushrooms flora pillars");
        var flora = pillars.replace("extension_v6 glowstone springs fire mushrooms flora pillars", "extension_v5 glowstone springs fire mushrooms flora");
        var mushrooms = flora.replace("extension_v5 glowstone springs fire mushrooms flora", "extension_v4 glowstone springs fire mushrooms");
        var fire = mushrooms.replace("extension_v4 glowstone springs fire mushrooms", "extension_v3 glowstone springs fire");
        var old = fire.replace("extension_v3 glowstone springs fire\n", "");
        var springs = fire.replace("extension_v3 glowstone springs fire", "extension_v2 glowstone springs");
        var previous = springs.replace("extension_v2 glowstone springs", "extension_v1 glowstone");
        for (String owner : java.util.List.of(current, forests, twisting, deltas, fungi, vines, pillars, flora, mushrooms, fire, springs, previous, old, old.replace("density_v1 logical", "density_v1 packaged_v11"))) {
            Files.writeString(file, owner);
            var runtime = assertInstanceOf(LogicalChunkGenerator.class,
                    CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
            assertEquals(owner, Files.readString(file));
            assertEquals(owner.equals(current), runtime.extensionSupport());
            assertEquals(owner.equals(current) || owner.equals(forests) || owner.equals(twisting), runtime.extensionTwisting());
            assertEquals(runtime.extensionTwisting() || owner.equals(deltas), runtime.extensionDeltas());
            assertEquals(runtime.extensionDeltas() || owner.equals(fungi), runtime.extensionFungi());
            assertEquals(runtime.extensionFungi() || owner.equals(vines), runtime.extensionVines());
            assertEquals(runtime.extensionVines() || owner.equals(pillars), runtime.extensionPillars());
            assertEquals(runtime.extensionPillars() || owner.equals(flora), runtime.extensionFlora());
            assertEquals(runtime.extensionFlora() || owner.equals(mushrooms), runtime.extensionMushrooms());
            assertEquals(runtime.extensionMushrooms() || owner.equals(fire), runtime.extensionFire());
            assertEquals(runtime.extensionFire() || owner.equals(springs), runtime.extensionSprings());
            assertEquals(runtime.extensionSprings() || owner.equals(previous), runtime.extensionGlowstone());
            assertSame(runtime, runtime.forPackagedV11Density(owner.contains("packaged_v11")));
            stop();
        }
        for (String invalid : java.util.List.of(current.replace("glowstone", "unknown"),
                current.replace(" springs", ""), fire.replace("extension_v3", "extension_v2"),
                mushrooms.replace("extension_v4", "extension_v3"), mushrooms.replace(" mushrooms", ""),
                flora.replace("extension_v5", "extension_v4"), flora.replace(" flora", ""),
                pillars.replace("extension_v6", "extension_v5"), pillars.replace(" pillars", ""),
                vines.replace("extension_v7", "extension_v6"), vines.replace(" vines", ""),
                fungi.replace("extension_v8", "extension_v7"), fungi.replace(" fungi", ""),
                current.replace("extension_v12", "extension_v11"), current.replace(" support", ""),
                forests.replace("extension_v11", "extension_v10"), forests.replace(" forests", ""),
                twisting.replace("extension_v10", "extension_v9"), twisting.replace(" twisting", ""),
                deltas.replace("extension_v9", "extension_v8"), deltas.replace(" deltas", ""),
                current.replace(" fire", ""), springs.replace("extension_v2", "extension_v1"),
                current.replace("density_v1 logical", "density_v1 packaged_v11"), current.replace("density_v1 logical\n", ""))) {
            Files.writeString(file, invalid);
            assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, authored));
            assertEquals(invalid, Files.readString(file));
            stop();
        }
    }

    @Test void olderAutomaticPolicyCannotSilentlyChangeDensityDispatch() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
        var file = dir.resolve(UnboundDimensions.OWNER);
        String owner = Files.readString(file);
        assertTrue(owner.endsWith("\ndensity_v1 logical\n"));
        stop();
        String previous = owner.substring(0, owner.lastIndexOf("density_v1"));
        for (var suffix : java.util.List.of("", "density_v1", "density_v1 unknown\n", "density_v1 logical\nextra\n")) {
            Files.writeString(file, previous + suffix);
            assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
            assertEquals(previous + suffix, Files.readString(file));
            assertNull(FrameRegistry.existing(dir));
        }
    }

    @Test void interruptedBeforeEitherFormatMarkerResumesOnlyWithTheOriginalPolicy() throws IOException {
        for (var stage : new String[]{"beforeIdentity", "beforeLayout"}) {
            var dir = DimensionType.getSaveDirectory(valley, root.resolve(stage));
            CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
            var owner = dir.resolve(UnboundDimensions.OWNER);
            var record = Files.readString(owner);
            var layout = Files.readString(dir.resolve(SectionStorageFormat.MARKER));
            stop();
            Files.delete(dir.resolve(SectionStorageFormat.MARKER));
            if (stage.equals("beforeIdentity")) Files.delete(dir.resolve(CoordinateIdentityStorage.MARKER));
            assertThrows(IllegalStateException.class,
                    () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, fixed(BiomeKeys.DESERT)));
            assertFalse(Files.exists(dir.resolve(SectionStorageFormat.MARKER)));
            assertEquals(record, Files.readString(owner));
            assertInstanceOf(LogicalChunkGenerator.class, CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
            assertEquals(layout, Files.readString(dir.resolve(SectionStorageFormat.MARKER)));
            assertEquals(CoordinateIdentity.COMPACT_NUMERIC, CoordinateIdentityStorage.open(dir));
            stop();
        }
    }

    @Test void packagedCopyReopensEditedTerrainOnlyWithItsOwnPolicy() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var fresh = assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
        var file = dir.resolve(UnboundDimensions.OWNER);
        var owner = Files.readString(file);
        assertSame(fresh, fresh.forPackagedV11Density(false));
        stop();
        // Model an offline copy with confirmed packaged provenance before any chunks exist.
        var packaged = owner.replace("density_v1 logical\n", "density_v1 packaged_v11\n");
        assertNotEquals(owner, packaged);
        Files.writeString(file, packaged);
        var pos = new ChunkPos(-4, 2);
        for (int pass = 0; pass < 2; pass++) {
            assertThrows(IllegalStateException.class, () ->
                    CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, fixed(BiomeKeys.DESERT)));
            var copy = assertInstanceOf(LogicalChunkGenerator.class,
                    CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
            assertSame(copy, copy.forPackagedV11Density(true));
            assertSame(fresh, fresh.forPackagedV11Density(false));
            assertEquals(fresh.coordinateIdentity(), copy.coordinateIdentity());
            assertSame(fresh.settings(), copy.settings());
            try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
                if (pass == 0) {
                    var edit = new NbtCompound();
                    edit.putInt("xPos", pos.x);
                    edit.putInt("zPos", pos.z);
                    edit.putInt("marker", 53);
                    store.write(pos, edit);
                } else assertEquals(53, store.read(pos).getInt("marker"));
            }
            assertEquals(packaged, Files.readString(file));
            stop();
        }
    }

    @Test void neitherAnExplicitGeneratorNorMissingPolicyMayReclaimAnAutomaticWorld() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        var effective = CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
        stop();
        var explicit = new DimensionOptions(plains.dimensionTypeEntry(), effective);
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, explicit));
        Files.delete(dir.resolve(UnboundDimensions.OWNER));
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
        assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
    }

    @Test void aForeignFixedImplementationOrVoidBiomeNeverBecomesStandardTerrain() throws IOException {
        var biome = registries.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
        var subclass = new FixedBiomeSource(biome) { };
        var custom = new DimensionOptions(plains.dimensionTypeEntry(),
                new NoiseChunkGenerator(subclass, ((NoiseChunkGenerator)plains.chunkGenerator()).getSettings()));
        for (var options : java.util.List.of(custom, fixed(BiomeKeys.THE_VOID))) {
            var dir = DimensionType.getSaveDirectory(valley, root);
            assertSame(options.chunkGenerator(), CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, options));
            assertFalse(Files.exists(dir));
            stop();
        }
    }

    @Test void refuseMixedNativePayloadOnReopenEvenWhenTheMarkersMatch() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
        stop();
        var nativeData = Files.writeString(Files.createDirectories(dir.resolve("entities")).resolve("r.0.1.mca"), "preserve");
        assertThrows(java.io.UncheckedIOException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
        assertEquals("preserve", Files.readString(nativeData));
        assertNull(FrameRegistry.existing(dir));
    }

    @Test void lateEntityAndPoiReadersRecheckTheEnrolledOwner() throws IOException {
        var dir = DimensionType.getSaveDirectory(valley, root);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains);
        var marker = dir.resolve(UnboundDimensions.OWNER);
        String saved = Files.readString(marker);
        Files.writeString(marker, saved.replace("minecraft:plains", "minecraft:desert"));
        assertThrows(IOException.class, () -> UnboundStorage.forDirectory(dir.resolve("entities"), true));
        Files.delete(marker);
        assertThrows(IOException.class, () -> UnboundStorage.forDirectory(dir.resolve("poi"), true));
        assertNull(FrameRegistry.existing(dir));
        Files.writeString(marker, saved);
        try (var reopened = UnboundStorage.forDirectory(dir.resolve("poi"), true).orElseThrow()) {
            assertEquals(valley.getValue().toString(), reopened.captureFrame().space().value());
        }
    }

    @Test void interruptedOwnerWriteNeverOpensNativeOrOverwritesTheOnlyRecord() throws IOException {
        var dir = Files.createDirectories(DimensionType.getSaveDirectory(valley, root));
        var temp = Files.writeString(dir.resolve(UnboundDimensions.OWNER + ".tmp"), "incomplete");
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, valley, plains));
        assertEquals("incomplete", Files.readString(temp));
        assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
        assertThrows(IOException.class, () -> UnboundStorage.forDirectory(dir.resolve("region"), true));
    }
}
