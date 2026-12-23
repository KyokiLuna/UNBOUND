package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.ServerDynamicRegistryType;
import net.minecraft.resource.DefaultResourcePackBuilder;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AutomaticFlatTest {
    private static final String LAYERS = """
            {"biome":"reef:shore","structure_overrides":[],"features":false,"lakes":false,
             "layers":[{"height":2,"block":"minecraft:granite"},{"height":1,"block":"minecraft:glass"},
                       {"height":1,"block":"minecraft:snow"}]}
            """;
    private DynamicRegistryManager manager;
    private Registry<DimensionOptions> dimensions;
    private RegistryKey<World> island;
    private DimensionOptions authored;

    @BeforeAll void load(@TempDir Path root) throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (!Registries.CHUNK_GENERATOR.containsId(new Identifier("unbound:logical")))
            Registry.register(Registries.CHUNK_GENERATOR, new Identifier("unbound:logical"), LogicalChunkGenerator.CODEC);
        var shipped = Path.of("build/resources/main");
        var pack = root.resolve("data/reef");
        Files.createDirectories(pack.resolve("worldgen/biome"));
        Files.copy(shipped.resolve("data/unbound/worldgen/biome/preset_bootstrap.json"), pack.resolve("worldgen/biome/shore.json"));
        Files.createDirectories(pack.resolve("dimension_type"));
        Files.createDirectories(pack.resolve("dimension/marsh"));
        for (int floor : new int[]{-128, 0, 48}) {
            var type = JsonParser.parseString(Files.readString(shipped.resolve("data/unbound/dimension_type/tall_overworld.json"))).getAsJsonObject();
            type.addProperty("min_y", floor);
            type.addProperty("height", 192);
            type.addProperty("logical_height", 144);
            type.addProperty("coordinate_scale", 3.25);
            Files.writeString(pack.resolve("dimension_type/band" + floor + ".json"), type.toString());
            Files.writeString(pack.resolve("dimension/marsh/island" + floor + ".json"), """
                    {"type":"reef:band%d","generator":{"type":"minecraft:flat","settings":%s}}
                    """.formatted(floor, LAYERS));
        }
        var vanilla = new DefaultResourcePackBuilder().withNamespaces("minecraft").withDefaultPaths().build();
        try (var data = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA, List.of(vanilla,
                new DirectoryResourcePack("shipped", shipped, false), new DirectoryResourcePack("external", root, false)))) {
            var base = ServerDynamicRegistryType.createCombinedDynamicRegistries();
            var loaded = RegistryLoader.load(data, base.getCombinedRegistryManager(), RegistryLoader.DYNAMIC_REGISTRIES);
            manager = base.with(ServerDynamicRegistryType.WORLDGEN, loaded).getCombinedRegistryManager();
            dimensions = RegistryLoader.load(data, manager, RegistryLoader.DIMENSION_REGISTRIES).get(RegistryKeys.DIMENSION);
        }
        island = key(-128);
        authored = dimensions.getOrThrow(RegistryKeys.toDimensionKey(island));
    }

    private RegistryKey<World> key(int floor) {
        return RegistryKey.of(RegistryKeys.WORLD, new Identifier("reef:marsh/island" + floor));
    }

    @AfterEach void close() {
        CanonicalStorageBootstrap.reset();
        FrameRegistry.reset();
    }

    private DimensionOptions open(Path dir, RegistryKey<World> id, DimensionOptions source) {
        return CanonicalStorageBootstrap.openWorld(dir, id, source, manager);
    }

    private DimensionOptions configured(String settings) {
        var config = FlatChunkGeneratorConfig.CODEC.parse(RegistryOps.of(JsonOps.INSTANCE, manager),
                JsonParser.parseString(settings)).result().orElseThrow();
        return new DimensionOptions(authored.dimensionTypeEntry(), new FlatChunkGenerator(config));
    }

    @Test void automaticSelectionKeepsNativeFloorThroughShiftsAndGeneratorRoundTrip(@TempDir Path root) {
        for (int floor : new int[]{-128, 0, 48}) {
            var id = key(floor);
            var source = dimensions.getOrThrow(RegistryKeys.toDimensionKey(id));
            var ops = RegistryOps.of(NbtOps.INSTANCE, manager);
            var before = DimensionOptions.CODEC.encodeStart(ops, source).result().orElseThrow();
            var selected = open(DimensionType.getSaveDirectory(id, root), id, source);
            var runtime = assertInstanceOf(LogicalChunkGenerator.class, selected.chunkGenerator());
            assertEquals(before, DimensionOptions.CODEC.encodeStart(ops, source).result().orElseThrow());
            assertEquals(id.getValue(), runtime.logicalDimension());
            assertEquals(CoordinateIdentity.COMPACT_NUMERIC, runtime.coordinateIdentity());
            assertEquals(3.25, selected.dimensionTypeEntry().value().coordinateScale());
            assertEquals(2 * FrameConstants.Y_WINDOW_HALF_BLOCKS, selected.dimensionTypeEntry().value().height());
            assertEquals(192, source.dimensionTypeEntry().value().height());
            var codec = LogicalChunkGenerator.CODEC;
            var encoded = codec.encodeStart(ops, runtime).result().orElseThrow();
            var decoded = codec.parse(ops, encoded).result().orElseThrow();
            var far = ExactInteger.parse("10^(10^100)");
            var origin = new SimulationOrigin(new SpaceId(id.getValue().toString()), far.negate(), far);
            for (var generator : List.of(runtime, decoded)) {
                assertEquals(floor, generator.generationBand().getBottomY());
                assertEquals(192, generator.generationBand().getHeight());
                assertEquals(floor + 4, generator.getSpawnHeight(generator.generationBand()));
                generator.initializeSampling(manager.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 71);
                for (int page : new int[]{-1, 0, 1}) {
                    var context = generator.context(new FrameState(origin, ExactInteger.ZERO, page));
                    int bottom = floor - page * 256;
                    var view = HeightLimitView.create(-512, 1024);
                    var column = context.call(() -> generator.getColumnSample(-1, 31, view, null));
                    assertFalse(column.getState(bottom - 1).isAir());
                    assertTrue(column.getState(bottom).isOf(Blocks.GRANITE));
                    assertTrue(column.getState(bottom + 2).isOf(Blocks.GLASS));
                    assertTrue(column.getState(bottom + 3).isAir());
                    assertTrue(column.getState(bottom + 4).isAir());
                    assertTrue(generator.getBiomeSource().getBiome(0, 0, 0, null)
                            .matchesKey(RegistryKey.of(RegistryKeys.BIOME, new Identifier("reef:shore"))));
                }
            }
        }
    }

    @Test void reopenedLayersAndStorageMustBelongToSameDefinition(@TempDir Path root) throws Exception {
        var dir = DimensionType.getSaveDirectory(island, root);
        var pos = new ChunkPos(-12, 9);
        var first = open(dir, island, authored);
        assertInstanceOf(LogicalChunkGenerator.class, first.chunkGenerator());
        var marker = dir.resolve(UnboundDimensions.OWNER);
        var original = Files.readString(marker);
        assertTrue(original.contains("flat_v1 ") && original.contains("reef:shore"));
        for (var kind : List.of("region", "entities", "poi")) {
            try (var storage = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                assertEquals(island.getValue().toString(), storage.captureFrame().space().value());
                var edit = new NbtCompound();
                edit.putInt("xPos", pos.x);
                edit.putInt("zPos", pos.z);
                edit.putString("marker", kind + " retained");
                storage.write(pos, edit);
            }
        }
        close();
        for (String changed : List.of(LAYERS.replace("granite", "basalt"), LAYERS.replace("reef:shore", "minecraft:desert"),
                LAYERS.replace("2,", "3,"), LAYERS.replace("features\":false", "features\":true"),
                LAYERS.replace("lakes\":false", "lakes\":true"), LAYERS.replace("[]", "[\"minecraft:villages\"]"),
                LAYERS.replace("\"structure_overrides\":[],", ""))) {
            var altered = configured(changed);
            assertThrows(IllegalStateException.class, () -> open(dir, island, altered), changed);
            assertNull(FrameRegistry.existing(dir));
            assertEquals(original, Files.readString(marker));
        }
        var moved = dimensions.getOrThrow(RegistryKeys.toDimensionKey(key(0)));
        assertThrows(IllegalStateException.class, () -> open(dir, island, moved));
        var restored = open(dir, island, configured(LAYERS));
        assertNotSame(first.chunkGenerator(), restored.chunkGenerator());
        assertEquals(original, Files.readString(marker));
        for (var kind : List.of("region", "entities", "poi")) {
            try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                assertEquals(kind + " retained", store.read(pos).getString("marker"));
            }
        }
    }

    @Test void oldNativePayloadAndUnknownImplementationsStayUnmodified(@TempDir Path root) throws Exception {
        var dir = DimensionType.getSaveDirectory(island, root);
        var file = Files.writeString(Files.createDirectories(dir.resolve("region")).resolve("r.-1.0.mca"), "old");
        assertSame(authored, open(dir, island, authored));
        assertEquals("old", Files.readString(file));
        assertTrue(UnboundStorage.forDirectory(dir.resolve("region"), true).isEmpty());
        assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
        var original = (FlatChunkGenerator)authored.chunkGenerator();
        var custom = new DimensionOptions(authored.dimensionTypeEntry(), new FlatChunkGenerator(original.getConfig()) { });
        var unknown = root.resolve("custom");
        assertSame(custom, open(unknown, island, custom));
        assertFalse(Files.exists(unknown));
        var primary = root.resolve("primary");
        assertSame(authored, open(primary, World.OVERWORLD, authored));
        assertFalse(Files.exists(primary));
    }

    @Test void intentionallyEmptyFlatWorldDoesNotAcquireADeepFloor(@TempDir Path root) {
        var empty = configured("{\"biome\":\"minecraft:the_void\",\"layers\":[],\"features\":true}");
        var logical = assertInstanceOf(LogicalChunkGenerator.class, open(root, island, empty).chunkGenerator());
        logical.initializeSampling(manager.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 4);
        var origin = FrameState.zero(new SpaceId(island.getValue().toString()));
        var view = HeightLimitView.create(-512, 1024);
        var column = logical.context(origin).call(() -> logical.getColumnSample(31, -1, view, null));
        for (int y = view.getBottomY(); y < view.getTopY(); y++) assertTrue(column.getState(y).isAir());
        assertTrue(logical.stratum().physicalBand(origin.verticalOrigin(), -512, -128).isEmpty());
    }
}
