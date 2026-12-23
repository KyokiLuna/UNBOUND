package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.LogicalMapMarkers;
import net.minecraft.item.map.MapState;
import dev.kyoki.unbound.frame.PlayerFrames;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.BuiltinRegistries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.dimension.DimensionTypes;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DimensionRoutingTest {
    @TempDir Path root;
    private static DimensionOptions nativeOptions, logical;
    @BeforeAll static void bootstrap() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var registries = BuiltinRegistries.createWrapperLookup();
        var type = registries.getWrapperOrThrow(RegistryKeys.DIMENSION_TYPE).getOrThrow(DimensionTypes.OVERWORLD);
        var settings = registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.OVERWORLD);
        var source = new FixedBiomeSource(registries.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS));
        nativeOptions = new DimensionOptions(type, new NoiseChunkGenerator(source, settings));
        logical = new DimensionOptions(type, new LogicalChunkGenerator(source, settings, new Identifier("unbound:overworld")));
    }

    private static RegistryKey<World> key(String name) {
        return RegistryKey.of(RegistryKeys.WORLD, new Identifier(name));
    }

    @Test void saveFolderAndDimensionPathCannotImpersonateThePagerNamespace() throws IOException {
        Path save = root.resolve("dimensions/unbound/my_save");
        for (var key : java.util.List.of(World.OVERWORLD, World.END, World.NETHER, key("pack:dimensions/unbound/my_save"))) {
            var dir = DimensionType.getSaveDirectory(key, save);
            CanonicalStorageBootstrap.beforeEntityStorage(dir, key, nativeOptions);
            for (String kind : new String[]{"entities", "poi", "region"}) {
                try (var claimed = UnboundStorage.forDirectory(dir.resolve(kind), true).orElse(null)) {
                    assertNull(claimed, "wrong pager for " + key + " in " + dir);
                }
            }
            assertNull(FrameRegistry.existing(dir));
            assertFalse(Files.exists(dir));
        }
    }

    @Test void actualKeyOwnsAllThreeStoresRegardlessOfTerrainSaltOrSaveName() throws IOException {
        Path save = root.resolve("dimensions/unbound/my_save");
        var key = key("unbound:valley/deep");
        var dir = DimensionType.getSaveDirectory(key, save);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical);
        var expected = new SpaceId(key.getValue().toString());
        for (String kind : new String[]{"entities", "region", "poi"}) {
            try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                assertEquals(expected, store.captureFrame().space());
                assertSame(FrameRegistry.existing(dir).state(), store.captureFrame());
            }
        }
    }

    @Test void foreignGeneratorOwnershipIsLocalToTheSaveAndSurvivesRestart() throws IOException {
        String name = "pack:valley/deep";
        var key = key(name);
        var a = root.resolve("a");
        var b = root.resolve("b");
        var dir = DimensionType.getSaveDirectory(key, a);
        var nativeDir = DimensionType.getSaveDirectory(key, b);
        var pos = new ChunkPos(10, -19);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical);
        CanonicalStorageBootstrap.beforeEntityStorage(nativeDir, key, nativeOptions);
        for (String kind : new String[]{"entities", "region", "poi"}) {
            assertTrue(UnboundStorage.forDirectory(nativeDir.resolve(kind), true).isEmpty());
            try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                assertEquals(name, store.captureFrame().space().value());
                assertSame(FrameRegistry.existing(dir).state(), store.captureFrame());
                if (kind.equals("region")) {
                    var edit = new NbtCompound();
                    edit.putInt("xPos", pos.x);
                    edit.putInt("zPos", pos.z);
                    edit.putString("changed", "valley");
                    store.write(pos, edit);
                }
            }
        }
        assertFalse(Files.exists(nativeDir));
        assertTrue(PlayerFrames.liveFrames(b).apply(name).isEmpty());
        assertSame(FrameRegistry.existing(dir).state(), PlayerFrames.liveFrames(a).apply(name).orElseThrow());
        CanonicalStorageBootstrap.reset();
        FrameRegistry.reset();
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, nativeOptions));
        CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical);
        try (var reopened = UnboundStorage.forDirectory(dir.resolve("region"), true).orElseThrow()) {
            assertEquals("valley", reopened.read(pos).getString("changed"));
            assertEquals(name, reopened.captureFrame().space().value());
        }
    }

    @Test void detachedMapsUsePersistedOwnershipEvenWithTheSameDimensionKey() {
        var key = key("pack:valley/deep");
        assertTrue(RebaseEngine.isUnbound(key, logical.chunkGenerator()));
        assertFalse(RebaseEngine.isUnbound(key, nativeOptions.chunkGenerator()));
        var data = MapState.of((byte)0, false, key).writeNbt(new NbtCompound());
        assertFalse(data.contains(LogicalMapMarkers.FORMAT));
        assertFalse(MapState.fromNbt(data).copy().writeNbt(new NbtCompound()).contains(LogicalMapMarkers.FORMAT));
        data.putInt(LogicalMapMarkers.FORMAT, 1);
        var chart = MapState.fromNbt(data);
        assertEquals(1, chart.writeNbt(new NbtCompound()).getInt(LogicalMapMarkers.FORMAT));
        assertEquals(1, chart.copy().writeNbt(new NbtCompound()).getInt(LogicalMapMarkers.FORMAT));
        data.putInt(LogicalMapMarkers.FORMAT, 42);
        var unsupported = MapState.fromNbt(data);
        assertTrue(LogicalMapMarkers.frozen(unsupported));
        assertEquals(42, unsupported.writeNbt(new NbtCompound()).getInt(LogicalMapMarkers.FORMAT));
    }

    @Test void parkingDimensionCannotBecomeALogicalWorld() {
        var dir = DimensionType.getSaveDirectory(RebaseEngine.LIMBO, root);
        assertThrows(IllegalStateException.class, () ->
                CanonicalStorageBootstrap.beforeEntityStorage(dir, RebaseEngine.LIMBO, logical));
        assertFalse(Files.exists(dir));
    }

    @Test void nativeSaveWithEvidenceOfPreviouslyMisroutedChunksRequiresExplicitRecovery() throws IOException {
        var key = key("pack:dimensions/unbound/valley");
        var dir = DimensionType.getSaveDirectory(key, root);
        var saved = Files.createDirectories(dir.resolve("unbound-pager/region"));
        var edit = Files.writeString(saved.resolve("preserve.ubr"), "old");
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, nativeOptions));
        assertEquals("old", Files.readString(edit));
        assertNull(FrameRegistry.existing(dir));
    }

    @Test void reopeningAnAmbiguousSavePreservesEditsAndRejectsMissingOrConflictingOwnership() throws IOException {
        var name = "unbound:valley/deep";
        var key = key(name);
        Path dir = DimensionType.getSaveDirectory(key, root.resolve("dimensions/unbound/outer"));
        Path region = dir.resolve("region");
        Path marker = dir.resolve("unbound-storage-owner");
        var pos = new ChunkPos(-9, 3);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical);
        try (var store = UnboundStorage.forDirectory(region, true).orElseThrow()) {
            var edit = new NbtCompound();
            edit.putInt("xPos", pos.x);
            edit.putInt("zPos", pos.z);
            edit.putString("changed", "survives reopen");
            store.write(pos, edit);
        }
        String owner = Files.readString(marker);
        assertEquals(name + "\ndensity_v1 logical\n", owner);
        CanonicalStorageBootstrap.reset();
        FrameRegistry.reset();
        assertThrows(IOException.class, () -> UnboundStorage.forDirectory(region, true),
                "a detached reader cannot infer a different address for a marked world");
        Files.writeString(marker, "unbound:other\n");
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
        assertEquals("unbound:other\n", Files.readString(marker));
        Files.delete(marker);
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
        assertFalse(Files.exists(marker));
        assertNull(FrameRegistry.existing(dir));
        Files.writeString(marker, owner);
        CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical);
        try (var reopened = UnboundStorage.forDirectory(region, true).orElseThrow()) {
            assertEquals("survives reopen", reopened.read(pos).getString("changed"));
            assertEquals(name, reopened.captureFrame().space().value());
        }
    }

    @Test void unmarkedExplicitTerrainCannotAcquireNewDensityRulesOnRestart() throws IOException {
        var key = key("unbound:overworld");
        var dir = DimensionType.getSaveDirectory(key, root);
        var payload = Files.writeString(Files.createDirectories(dir.resolve("unbound-pager")).resolve("edit"), "keep");
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
        assertFalse(Files.exists(dir.resolve(UnboundDimensions.OWNER)));
        assertEquals("keep", Files.readString(payload));
        assertNull(FrameRegistry.existing(dir));
    }

    @Test void explicitDensityIntentSurvivesRestartAndRejectsLateChanges() throws IOException {
        var key = key("unbound:overworld");
        var dir = DimensionType.getSaveDirectory(key, root);
        var marker = dir.resolve(UnboundDimensions.OWNER);
        assertSame(logical.chunkGenerator(), CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
        assertEquals("unbound:overworld\ndensity_v1 logical\n", Files.readString(marker));
        CanonicalStorageBootstrap.reset();
        assertSame(logical.chunkGenerator(), CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
        Files.writeString(marker, "unbound:overworld\ndensity_v1 unknown\n");
        for (var kind : java.util.List.of("region", "entities", "poi"))
            assertThrows(IOException.class, () -> UnboundStorage.forDirectory(dir.resolve(kind), true));
        CanonicalStorageBootstrap.reset();
        assertThrows(IllegalStateException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
        assertNull(FrameRegistry.existing(dir));
    }

    @Test void legacyGeneratorCannotHideNativeDataInAnyStore() throws IOException {
        for (String kind : new String[]{"entities", "region", "poi"}) {
            var key = key("unbound:archive/" + kind);
            Path dir = DimensionType.getSaveDirectory(key, root);
            var chunks = Files.createDirectories(dir.resolve(kind));
            Path nativeRegion = Files.writeString(chunks.resolve(kind.equals("poi") ? "c.1.1.mcc" : "r.0.0.mca"), "prior edit");
            assertThrows(UncheckedIOException.class, () -> CanonicalStorageBootstrap.beforeEntityStorage(dir, key, logical));
            assertEquals("prior edit", Files.readString(nativeRegion));
            assertFalse(Files.exists(dir.resolve("unbound-pager")));
            assertNull(FrameRegistry.existing(dir));
        }
    }

    @Test void playerFrameLookupUsesExactIdsAndOnlyOpenedFrames() throws IOException {
        var requested = "pack:valley/deep";
        var dir = DimensionType.getSaveDirectory(key(requested), root);
        var live = FrameRegistry.forDimension(dir, new SpaceId(requested));
        var frames = PlayerFrames.liveFrames(root);
        assertEquals(live.state(), frames.apply(requested).orElseThrow());
        assertTrue(frames.apply("other:valley/deep").isEmpty());
        assertTrue(frames.apply("pack:valley/tmp/../deep").isEmpty());
        var data = new NbtCompound();
        data.putString("Dimension", requested);
        data.putString("SpawnDimension", "other:valley/deep");
        PlayerFrames.stamp(data, frames, root);
        assertEquals(java.util.Set.of(requested), data.getCompound(PlayerFrames.KEY).getKeys());
    }

    @Test void aStackedNamespaceAliasCannotAcquireALivePlayerFrame() throws IOException {
        FrameRegistry.forDimension(root.resolve("dimensions/unbound/valley"), new SpaceId("unbound:valley"));
        assertTrue(PlayerFrames.liveFrames(root).apply("unbound:somewhere/../valley").isEmpty());
    }
}
