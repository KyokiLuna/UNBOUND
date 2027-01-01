package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.registry.BuiltinRegistries;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.resource.DefaultResourcePackBuilder;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.dimension.DimensionTypes;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.level.LevelProperties;
import net.minecraft.world.level.storage.LevelStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeWindowTest {
    @TempDir Path root;
    private static RegistryWrapper.WrapperLookup registries;
    private static RegistryKey<World> world;
    private static RegistryKey<DimensionType> custom;

    @BeforeAll static void bootstrap() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        registries = BuiltinRegistries.createWrapperLookup();
        world = RegistryKey.of(RegistryKeys.WORLD, new Identifier("foreign:cave/lake"));
        custom = RegistryKey.of(RegistryKeys.DIMENSION_TYPE, new Identifier("pack:underground/moon"));
    }

    @AfterEach void close() {
        FrameRegistry.reset();
        CanonicalStorageBootstrap.reset();
    }

    private DynamicRegistryManager.Immutable load(double scale) throws IOException {
        var path = root.resolve("data/pack/dimension_type/underground/moon.json");
        Files.createDirectories(path.getParent());
        var original = registries.getWrapperOrThrow(RegistryKeys.DIMENSION_TYPE).getOrThrow(DimensionTypes.OVERWORLD).value();
        var json = DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, original).result().orElseThrow().getAsJsonObject();
        json.addProperty("coordinate_scale", scale);
        json.addProperty("ambient_light", 0.25);
        json.addProperty("has_ceiling", true);
        Files.writeString(path, json.toString());
        var defaults = new DefaultResourcePackBuilder().withNamespaces("minecraft").withDefaultPaths().build();
        try (var data = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA,
                List.of(defaults, new DirectoryResourcePack("extra", root, false)))) {
            return RegistryLoader.load(data, DynamicRegistryManager.of(Registries.REGISTRIES),
                    List.of(new RegistryLoader.Entry<>(RegistryKeys.DIMENSION_TYPE, DimensionType.CODEC)));
        }
    }

    private DimensionOptions noise(Registry<DimensionType> types, RegistryKey<DimensionType> source) {
        var biomes = registries.getWrapperOrThrow(RegistryKeys.BIOME);
        boolean end = source == DimensionTypes.THE_END;
        boolean nether = source == DimensionTypes.THE_NETHER;
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(
                end ? ChunkGeneratorSettings.END : nether ? ChunkGeneratorSettings.NETHER : ChunkGeneratorSettings.OVERWORLD);
        var biomeSource = end ? TheEndBiomeSource.createVanilla(biomes)
                : new FixedBiomeSource(biomes.getOrThrow(nether ? BiomeKeys.NETHER_WASTES : BiomeKeys.PLAINS));
        return new DimensionOptions(types.entryOf(source), new NoiseChunkGenerator(biomeSource, settings));
    }

    // Use vanilla's session lock, atomic metadata write and player directory creation.
    // This fixture only loads dimension types, so supply a minimal metadata payload.
    private LevelProperties properties() {
        return new LevelProperties(new LevelInfo("primary", GameMode.SURVIVAL, false, Difficulty.NORMAL, true,
                new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(31, true, false),
                LevelProperties.SpecialProperty.NONE, Lifecycle.stable()) {
            @Override public NbtCompound cloneWorldNbt(DynamicRegistryManager manager, NbtCompound player) {
                var nbt = new NbtCompound();
                nbt.putBoolean("initialized", isInitialized());
                return nbt;
            }
        };
    }

    private DimensionOptions primary(LevelStorage.Session session, LevelProperties properties,
            DimensionOptions authored, DynamicRegistryManager manager) {
        return CanonicalStorageBootstrap.openWorld(session, properties,
                World.OVERWORLD, authored, manager);
    }

    @Test void firstPrimaryWriteCanEnrollAndRestartUnderTheSameOwner() throws Exception {
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var tall = RuntimeWindows.resolve(world, noise(types, DimensionTypes.OVERWORLD), types);
        var storage = LevelStorage.create(root.resolve("saves"));
        String owner;
        try (var session = storage.createSession("fresh")) {
            var dir = session.getWorldDirectory(World.OVERWORLD);
            Files.createDirectories(dir.resolve("datapacks"));
            var fresh = properties();
            session.backupLevelDataFile(manager, fresh);
            session.createSaveHandler();
            assertTrue(Files.isRegularFile(dir.resolve("level.dat")));
            assertFalse(UnboundDimensions.fresh(dir, World.OVERWORLD.getValue()));
            assertInstanceOf(LogicalChunkGenerator.class, primary(session, fresh, tall, manager).chunkGenerator());
            owner = Files.readString(dir.resolve(UnboundDimensions.OWNER));
            assertTrue(owner.startsWith("minecraft:overworld\nnoise_v1 "));
            assertTrue(Files.isRegularFile(dir.resolve(CoordinateIdentityStorage.MARKER)));
            assertTrue(Files.isRegularFile(dir.resolve(SectionStorageFormat.MARKER)));
        }
        close();
        try (var session = storage.createSession("fresh")) {
            var existing = properties();
            existing.setInitialized(true);
            session.backupLevelDataFile(manager, existing);
            assertInstanceOf(LogicalChunkGenerator.class, primary(session, existing, tall, manager).chunkGenerator());
            assertEquals(owner, Files.readString(session.getWorldDirectory(World.OVERWORLD).resolve(UnboundDimensions.OWNER)));
        }
    }

    @Test void freshStockHeightPrimaryBindsBothTypesAndChecksThemOnRestart() throws Exception {
        var manager = load(3.25);
        var storage = LevelStorage.create(root.resolve("saves"));
        String owner;
        try (var session = storage.createSession("standard")) {
            var properties = properties();
            session.backupLevelDataFile(manager, properties);
            session.createSaveHandler();
            var source = noise(manager.get(RegistryKeys.DIMENSION_TYPE), DimensionTypes.OVERWORLD);
            var actual = primary(session, properties, source, manager);
            assertInstanceOf(LogicalChunkGenerator.class, actual.chunkGenerator());
            assertEquals(384, source.dimensionTypeEntry().value().height());
            assertEquals(2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, actual.dimensionTypeEntry().value().height());
            var dir = session.getWorldDirectory(World.OVERWORLD);
            owner = Files.readString(dir.resolve(UnboundDimensions.OWNER));
            assertTrue(owner.startsWith("minecraft:overworld\nnoise_v1 "));
            assertTrue(owner.contains("source_v1 minecraft:overworld\n"));
            try (var store = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
                assertEquals("minecraft:overworld", store.captureFrame().space().value());
            }
        }
        close();
        var reloaded = load(3.25);
        try (var session = storage.createSession("standard")) {
            var existing = properties();
            existing.setInitialized(true);
            session.backupLevelDataFile(reloaded, existing);
            var types = reloaded.get(RegistryKeys.DIMENSION_TYPE);
            var source = noise(types, DimensionTypes.OVERWORLD);
            assertThrows(IllegalStateException.class, () -> primary(session, existing, noise(types, custom), reloaded));
            assertInstanceOf(LogicalChunkGenerator.class, primary(session, existing, source, reloaded).chunkGenerator());
            assertEquals(owner, Files.readString(session.getWorldDirectory(World.OVERWORLD).resolve(UnboundDimensions.OWNER)));
        }
    }

    @Test void nativeNetherRequiresItsOwnLogicalPrimaryAndNeverClaimsOldRegions() throws Exception {
        checkNativePair(World.NETHER, DimensionTypes.THE_NETHER);
    }

    @Test void nativeEndRequiresItsOwnLogicalPrimaryAndNeverClaimsOldRegions() throws Exception {
        checkNativePair(World.END, DimensionTypes.THE_END);
    }

    private void checkNativePair(RegistryKey<World> dimension, RegistryKey<DimensionType> type) throws Exception {
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var storage = LevelStorage.create(root.resolve("saves"));
        var primary = noise(types, DimensionTypes.OVERWORLD);
        var endpoint = noise(types, type);
        String owner;
        try (var session = storage.createSession("pair")) {
            var props = properties();
            session.backupLevelDataFile(manager, props);
            assertInstanceOf(LogicalChunkGenerator.class, primary(session, props, primary, manager).chunkGenerator());
            var actual = CanonicalStorageBootstrap.openWorld(session, props, dimension, endpoint, manager);
            assertInstanceOf(LogicalChunkGenerator.class, actual.chunkGenerator());
            assertEquals(dimension == World.NETHER ? 8.0 : 1.0, actual.dimensionTypeEntry().value().coordinateScale());
            assertEquals(dimension == World.NETHER, actual.dimensionTypeEntry().value().ultrawarm());
            assertSame(types.get(type), ((RuntimeWindows.Origin)(Object)actual.dimensionTypeEntry().value()).unbound$windowSource());
            assertEquals(2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, actual.dimensionTypeEntry().value().height());
            var dir = session.getWorldDirectory(dimension);
            owner = Files.readString(dir.resolve(UnboundDimensions.OWNER));
            assertTrue(owner.startsWith(dimension.getValue() + "\nnoise_v1 "));
            assertTrue(owner.contains("source_v1 " + type.getValue() + "\n"));
            for (String kind : List.of("region", "entities", "poi")) {
                try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                    assertEquals(dimension.getValue().toString(), store.captureFrame().space().value());
                }
            }
        }
        try (var session = storage.createSession("unrelated")) {
            assertSame(endpoint, CanonicalStorageBootstrap.openWorld(session, properties(), dimension, endpoint, manager));
            assertFalse(Files.exists(session.getWorldDirectory(dimension).resolve(UnboundDimensions.OWNER)));
        }
        close();
        try (var session = storage.createSession("pair")) {
            var existing = properties();
            existing.setInitialized(true);
            assertThrows(IllegalStateException.class, () ->
                    CanonicalStorageBootstrap.openWorld(session, existing, dimension, endpoint, manager));
            assertInstanceOf(LogicalChunkGenerator.class, primary(session, existing, primary, manager).chunkGenerator());
            assertThrows(IllegalStateException.class, () ->
                    CanonicalStorageBootstrap.openWorld(session, properties(), dimension, endpoint, manager));
            assertInstanceOf(LogicalChunkGenerator.class,
                    CanonicalStorageBootstrap.openWorld(session, existing, dimension, endpoint, manager).chunkGenerator());
            assertEquals(owner, Files.readString(session.getWorldDirectory(dimension).resolve(UnboundDimensions.OWNER)));
        }
        close();
        try (var session = storage.createSession("existing")) {
            var props = properties();
            session.backupLevelDataFile(manager, props);
            assertInstanceOf(LogicalChunkGenerator.class, primary(session, props, primary, manager).chunkGenerator());
            var dir = session.getWorldDirectory(dimension);
            var file = Files.writeString(Files.createDirectories(dir.resolve("region")).resolve("r.0.0.mca"), "existing");
            assertSame(endpoint, CanonicalStorageBootstrap.openWorld(session, props, dimension, endpoint, manager));
            assertEquals("existing", Files.readString(file));
            assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
        }
    }

    @Test void primaryMetadataAloneNeverProvesFreshness() throws Exception {
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var tall = RuntimeWindows.resolve(world, noise(types, DimensionTypes.OVERWORLD), types);
        var storage = LevelStorage.create(root.resolve("saves"));
        for (String scenario : List.of("existing", "earlier", "initialized", "swapped", "region", "player",
                "other", "link", "changed", "save")) {
            try (var session = storage.createSession(scenario)) {
                var dir = session.getWorldDirectory(World.OVERWORLD);
                var initial = properties();
                if (scenario.equals("existing")) Files.writeString(dir.resolve("level.dat"), "previous");
                if (scenario.equals("earlier")) Files.writeString(dir.resolve("level.dat_old"), "previous");
                if (scenario.equals("initialized")) initial.setInitialized(true);
                if (scenario.equals("save")) session.backupLevelDataFile(manager, initial, null);
                else session.backupLevelDataFile(manager, initial);
                session.createSaveHandler();
                switch (scenario) {
                    case "region" -> Files.createDirectories(dir.resolve("region"));
                    case "player" -> Files.writeString(dir.resolve("playerdata/uuid.dat"), "original");
                    case "other" -> Files.createDirectory(dir.resolve("other"));
                    case "link" -> Files.createSymbolicLink(dir.resolve("datapacks"), root);
                    case "changed" -> Files.writeString(dir.resolve("level.dat"), "replaced");
                    case "swapped" -> initial = properties();
                }
                assertSame(tall, primary(session, initial, tall, manager), scenario);
                assertTrue(Files.notExists(dir.resolve(UnboundDimensions.OWNER)), scenario);
                assertTrue(Files.notExists(dir.resolve(CoordinateIdentityStorage.MARKER)), scenario);
            }
        }
    }

    @Test void packetKeepsTheRealWorldKeyAndBothTypeDefinitions() throws Exception {
        Class.forName(net.minecraft.server.world.ServerWorld.class.getName());
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var original = noise(types, custom);
        var dir = DimensionType.getSaveDirectory(world, root);
        var runtime = CanonicalStorageBootstrap.beforeWorld(dir, world, original, types);
        assertInstanceOf(LogicalChunkGenerator.class, runtime.chunkGenerator());
        var key = runtime.dimensionTypeEntry().getKey().orElseThrow();
        assertNotEquals(custom, key);
        assertSame(types.entryOf(key), runtime.dimensionTypeEntry());
        assertSame(types.entryOf(custom), original.dimensionTypeEntry());
        assertInstanceOf(NoiseChunkGenerator.class, original.chunkGenerator());
        var packet = new GameJoinS2CPacket(1, false, GameMode.SURVIVAL, null, Set.of(world), manager, key,
                world, 5, 3, 8, 8, false, true, false, false, Optional.empty(), 0);
        var buffer = new PacketByteBuf(Unpooled.buffer());
        try {
            packet.write(buffer);
            var decoded = new GameJoinS2CPacket(buffer);
            assertEquals(0, buffer.readableBytes());
            assertEquals(world, decoded.dimensionId());
            assertEquals(key, decoded.dimensionType());
            var remote = decoded.registryManager().get(RegistryKeys.DIMENSION_TYPE);
            assertEquals(384, remote.getOrThrow(custom).height());
            var actual = remote.getOrThrow(key);
            assertEquals(-FrameConstants.Y_WINDOW_HALF_BLOCKS, actual.minY());
            assertEquals(2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, actual.height());
            assertEquals(actual.height(), actual.logicalHeight());
            assertEquals(3.25, actual.coordinateScale());
            assertTrue(actual.hasCeiling());
            assertEquals(0.25f, actual.ambientLight());
        } finally { buffer.release(); }
        try (var store = UnboundStorage.forDirectory(dir.resolve("entities"), true).orElseThrow()) {
            assertEquals(world.getValue().toString(), store.captureFrame().space().value());
        }
    }

    @Test void stockTypeFamiliesKeepEveryNonWindowFieldInForeignDimensions() throws IOException {
        var types = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        for (var key : List.of(DimensionTypes.OVERWORLD, DimensionTypes.THE_NETHER, DimensionTypes.THE_END, DimensionTypes.OVERWORLD_CAVES)) {
            var dir = DimensionType.getSaveDirectory(world, root.resolve(key.getValue().getPath()));
            var authored = noise(types, key);
            var runtime = CanonicalStorageBootstrap.beforeWorld(dir, world, authored, types);
            assertInstanceOf(LogicalChunkGenerator.class, runtime.chunkGenerator());
            var tall = runtime.dimensionTypeEntry().value();
            assertEquals(2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, tall.height());
            var expected = DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, authored.dimensionTypeEntry().value())
                    .result().orElseThrow().getAsJsonObject();
            expected.addProperty("min_y", tall.minY());
            expected.addProperty("height", tall.height());
            expected.addProperty("logical_height", tall.logicalHeight());
            assertEquals(expected, DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, tall).result().orElseThrow());
        }
    }

    @Test void changedTypeRefusesReopenButMatchingFreshRegistryCanResume() throws IOException {
        var dir = DimensionType.getSaveDirectory(world, root);
        var first = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        CanonicalStorageBootstrap.beforeWorld(dir, world, noise(first, custom), first);
        close();
        var changed = load(7.5).get(RegistryKeys.DIMENSION_TYPE);
        assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.beforeWorld(dir, world, noise(changed, custom), changed));
        var same = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.beforeWorld(dir, world, noise(same, custom), same).chunkGenerator());
    }

    @Test void existingNativeDataCannotChangeHeightOrStorage() throws IOException {
        var types = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        var options = noise(types, custom);
        var dir = DimensionType.getSaveDirectory(world, root);
        var file = Files.writeString(Files.createDirectories(dir.resolve("region")).resolve("r.2.3.mca"), "old");
        assertSame(options, CanonicalStorageBootstrap.beforeWorld(dir, world, options, types));
        assertEquals("old", Files.readString(file));
        assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
    }

    @Test void anAuthoredTypeEvenWithMatchingFieldsCannotImpersonateTheRuntimeType() throws IOException {
        var initial = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        var runtime = CanonicalStorageBootstrap.beforeWorld(root.resolve("first"), world, noise(initial, custom), initial);
        var id = runtime.dimensionTypeEntry().getKey().orElseThrow().getValue();
        var file = root.resolve("data/" + id.getNamespace() + "/dimension_type/" + id.getPath() + ".json");
        Files.createDirectories(file.getParent());
        var encoded = DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, runtime.dimensionTypeEntry().value()).result().orElseThrow();
        Files.writeString(file, encoded.toString());
        var types = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        var options = noise(types, custom);
        assertSame(options, CanonicalStorageBootstrap.beforeWorld(root.resolve("second"), world, options, types));
        assertFalse(Files.exists(root.resolve("second")));
        assertEquals(encoded, DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, types.get(id)).result().orElseThrow());
        close();
        assertThrows(IllegalStateException.class, () ->
                CanonicalStorageBootstrap.beforeWorld(root.resolve("first"), world, options, types));
    }

    @Test void aClippedNativeBandCannotGainPreviouslyAbsentTerrain() throws IOException {
        var types = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        var source = noise(types, custom);
        var clipped = new DimensionOptions(types.entryOf(DimensionTypes.THE_NETHER), source.chunkGenerator());
        var dir = root.resolve("clipped");
        assertSame(clipped, CanonicalStorageBootstrap.beforeWorld(dir, world, clipped, types));
        assertFalse(Files.exists(dir));
    }

    @Test void neverMixTypeEntriesBetweenDifferentRegistries() throws IOException {
        var first = load(2).get(RegistryKeys.DIMENSION_TYPE);
        var second = load(2).get(RegistryKeys.DIMENSION_TYPE);
        var source = noise(first, custom);
        var dir = root.resolve("other");
        assertSame(source, RuntimeWindows.resolve(world, source, second));
        assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.beforeWorld(dir, world, source, second));
        assertFalse(Files.exists(dir));
    }

    @Test void staleTallTypeCannotEnrollOrReopenEvenWithAnIdenticalKeyAndValue() throws IOException {
        var first = load(3.25).get(RegistryKeys.DIMENSION_TYPE);
        var stale = RuntimeWindows.resolve(world, noise(first, custom), first);
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var current = RuntimeWindows.resolve(world, noise(types, custom), types);
        assertEquals(stale.dimensionTypeEntry().getKey(), current.dimensionTypeEntry().getKey());
        assertNotSame(stale.dimensionTypeEntry(), current.dimensionTypeEntry());
        assertEquals(DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, stale.dimensionTypeEntry().value()).result().orElseThrow(),
                DimensionType.CODEC.encodeStart(JsonOps.INSTANCE, current.dimensionTypeEntry().value()).result().orElseThrow());
        var dir = root.resolve("tall");
        var failure = assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.openWorld(dir, world, stale, manager));
        assertTrue(failure.getMessage().contains(world.getValue().toString()));
        assertTrue(failure.getMessage().contains(current.dimensionTypeEntry().getKey().orElseThrow().getValue().toString()));
        assertFalse(Files.exists(dir));
        var enrolled = CanonicalStorageBootstrap.openWorld(dir, world, current, manager);
        assertInstanceOf(LogicalChunkGenerator.class, enrolled.chunkGenerator());
        var owner = Files.readAllBytes(dir.resolve(UnboundDimensions.OWNER));
        var live = UnboundDimensions.spaceOf(dir.resolve("entities")).orElseThrow();
        assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.openWorld(dir, world, stale, manager));
        assertEquals(live, UnboundDimensions.spaceOf(dir.resolve("entities")).orElseThrow());
        close();
        assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.openWorld(dir, world, stale, manager));
        assertArrayEquals(owner, Files.readAllBytes(dir.resolve(UnboundDimensions.OWNER)));
        assertThrows(IOException.class, () -> UnboundDimensions.spaceOf(dir.resolve("entities")));
        assertInstanceOf(LogicalChunkGenerator.class,
                CanonicalStorageBootstrap.openWorld(dir, world, current, manager).chunkGenerator());
        assertEquals(live, UnboundDimensions.spaceOf(dir.resolve("poi")).orElseThrow());
    }

    @Test void anInlineTypeOrStaleExplicitWorldCannotPublishStorage() throws IOException {
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var tall = RuntimeWindows.resolve(world, noise(types, custom), types);
        var inline = new DimensionOptions(RegistryEntry.of(tall.dimensionTypeEntry().value()), tall.chunkGenerator());
        var dir = root.resolve("inline");
        assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.openWorld(dir, world, inline, manager));
        assertFalse(Files.exists(dir));
        var selected = CanonicalStorageBootstrap.openWorld(root.resolve("source"), world, tall, manager);
        assertInstanceOf(LogicalChunkGenerator.class, selected.chunkGenerator());
        close();
        var replacement = load(7.5);
        assertThrows(IllegalStateException.class,
                () -> CanonicalStorageBootstrap.openWorld(dir, world, selected, replacement));
        assertFalse(Files.exists(dir));
        assertNull(FrameRegistry.existing(dir));
        assertTrue(UnboundDimensions.spaceOf(dir.resolve("region")).isEmpty());
    }

    @Test void refusedTypeDoesNotConsumeTheFirstPrimaryWrite() throws Exception {
        var first = load(7.5).get(RegistryKeys.DIMENSION_TYPE);
        var stale = RuntimeWindows.resolve(world, noise(first, custom), first);
        var manager = load(3.25);
        var types = manager.get(RegistryKeys.DIMENSION_TYPE);
        var storage = LevelStorage.create(root.resolve("saves"));
        try (var session = storage.createSession("retry")) {
            var fresh = properties();
            session.backupLevelDataFile(manager, fresh);
            var dir = session.getWorldDirectory(World.OVERWORLD);
            var metadata = Files.readAllBytes(dir.resolve("level.dat"));
            assertThrows(IllegalStateException.class, () -> primary(session, fresh, stale, manager));
            assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
            assertArrayEquals(metadata, Files.readAllBytes(dir.resolve("level.dat")));
            assertFalse(((PrimaryCreation.Session)session).unbound$hasLogicalPrimary(fresh));
            var current = primary(session, fresh, noise(types, custom), manager);
            assertInstanceOf(LogicalChunkGenerator.class, current.chunkGenerator());
            assertEquals(3.25, current.dimensionTypeEntry().value().coordinateScale());
            assertTrue(((PrimaryCreation.Session)session).unbound$hasLogicalPrimary(fresh));
        }
    }
}
