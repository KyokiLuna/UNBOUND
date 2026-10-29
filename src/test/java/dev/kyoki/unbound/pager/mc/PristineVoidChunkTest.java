package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtShort;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PristineVoidChunkTest {
    private static final SpaceId SPACE = new SpaceId("unbound:pristine_test");
    private static final int VERSION = UnboundStorage.WORLDGEN_VERSION;
    @TempDir Path scratch;

    @BeforeAll static void version() { SharedConstants.createGameVersion(); }

    private static FrameState farFrame() { return new FrameState(FrameState.zero(SPACE).origin(), BigInteger.valueOf(488)); }
    private static PristineVoidChunk.GeneratorInfo generator() { return new PristineVoidChunk.GeneratorInfo(VERSION, -64, 320); }
    private static boolean pristine(NbtCompound nbt) { return PristineVoidChunk.canElide(StorageTranslation.Kind.REGION, nbt, farFrame(), VERSION, generator()); }

    @Test void acceptsOnlyCurrentGeneratorVersionInAnEntirelyVoidWindow() {
        assertTrue(pristine(chunk()));
        assertFalse(PristineVoidChunk.canElide(StorageTranslation.Kind.REGION, chunk(), farFrame(), VERSION - 1, generator()));
        assertFalse(PristineVoidChunk.canElide(StorageTranslation.Kind.REGION, chunk(), farFrame(), VERSION, new PristineVoidChunk.GeneratorInfo(VERSION - 1, -64, 320)));
        assertFalse(PristineVoidChunk.canElide(StorageTranslation.Kind.REGION, chunk(), FrameState.zero(SPACE), VERSION, generator()));
        assertFalse(PristineVoidChunk.canElide(StorageTranslation.Kind.REGION, chunk(), new FrameState(FrameState.zero(SPACE).origin(), BigInteger.ONE), VERSION,
                new PristineVoidChunk.GeneratorInfo(VERSION, -2032, 2032)));
    }

    @Test void editsBiomeChangesAndUnknownFieldsAlwaysPersist() {
        var block = chunk();
        block.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).getCompound("block_states")
                .getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:stone");
        assertFalse(pristine(block));
        var biome = chunk();
        biome.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).getCompound("biomes")
                .getList("palette", NbtElement.STRING_TYPE).set(0, NbtString.of("minecraft:plains"));
        assertFalse(pristine(biome));
        var custom = chunk(); custom.putString("another_mod:state", "must survive"); assertFalse(pristine(custom));
        var nested = chunk(); nested.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).putInt("custom", 42); assertFalse(pristine(nested));
        var inhabited = chunk(); inhabited.putLong("InhabitedTime", 1); assertFalse(pristine(inhabited));
    }

    @Test void blockEntitiesMobsTicksPostprocessingAndStructuresAreNeverElided() {
        for (String key : List.of("block_entities", "entities", "block_ticks", "fluid_ticks")) {
            var nbt = chunk(); var entry = new NbtCompound(); entry.putString("id", "minecraft:sentinel");
            var values = new NbtList(); values.add(entry); nbt.put(key, values);
            assertFalse(pristine(nbt), key);
        }
        var post = chunk(); post.getList("PostProcessing", NbtElement.LIST_TYPE).getList(0).add(NbtShort.of((short) 1)); assertFalse(pristine(post));
        var structures = chunk(); structures.getCompound("structures").getCompound("starts").put("minecraft:stronghold", new NbtCompound()); assertFalse(pristine(structures));
        for (String key : List.of("blending_data", "below_zero_retrogen", "UpgradeData")) {
            var nbt = chunk(); nbt.put(key, new NbtCompound()); assertFalse(pristine(nbt), key);
        }
    }

    @Test void incompleteMalformedOrUnlitSectionDataPersists() {
        var missing = chunk(); missing.getList("sections", NbtElement.COMPOUND_TYPE).remove(0); assertFalse(pristine(missing));
        var malformed = chunk(); malformed.putString("block_ticks", "not a list"); assertFalse(pristine(malformed));
        var paletteData = chunk(); paletteData.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).getCompound("block_states").putLongArray("data", new long[]{0}); assertFalse(pristine(paletteData));
        var light = chunk(); light.putBoolean("isLightOn", false); assertFalse(pristine(light));
        var blockLight = chunk(); blockLight.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).putByteArray("BlockLight", new byte[]{1}); assertFalse(pristine(blockLight));
    }

    @Test void emptyEntityAndPoiStoresElideButAnyPositionBearingStatePersists() {
        var entities = new NbtCompound(); entities.putInt("DataVersion", dataVersion()); entities.putIntArray("Position", new int[]{2, 3}); entities.put("Entities", new NbtList());
        assertTrue(PristineVoidChunk.canElide(StorageTranslation.Kind.ENTITIES, entities, farFrame(), VERSION, generator()));
        var mob = new NbtCompound(); mob.putString("id", "minecraft:cow"); entities.getList("Entities", NbtElement.COMPOUND_TYPE).add(mob);
        assertFalse(PristineVoidChunk.canElide(StorageTranslation.Kind.ENTITIES, entities, farFrame(), VERSION, generator()));
        var poi = new NbtCompound(); poi.putInt("DataVersion", dataVersion()); poi.put("Sections", new NbtCompound());
        assertTrue(PristineVoidChunk.canElide(StorageTranslation.Kind.POI, poi, farFrame(), VERSION, generator()));
        poi.getCompound("Sections").put("-4", new NbtCompound());
        assertFalse(PristineVoidChunk.canElide(StorageTranslation.Kind.POI, poi, farFrame(), VERSION, generator()));
    }

    @Test void liveStorageWritesNoRegionBytesForPristineVoidAndEraseRemovesOldEdits() throws Exception {
        Path directory = scratch.resolve("dimensions/unbound/pristine_test/region");
        try (var storage = UnboundStorage.forDirectory(directory, true).orElseThrow()) {
            var frame = FrameRegistry.existing(directory.getParent()); frame.commit(farFrame());
            PristineVoidChunk.registerGenerator(frame, VERSION, -64, 320);
            ChunkPos pos = new ChunkPos(2, 3);
            storage.write(pos, chunk()); storage.sync();
            assertNull(storage.read(pos)); assertEquals(0, regionBytes(storage.root()));
            var edited = chunk(); edited.putString("custom_edit", "keep"); storage.write(pos, edited); storage.sync();
            assertNotNull(storage.read(pos)); assertTrue(regionBytes(storage.root()) > 0);
            storage.write(pos, chunk()); storage.sync();
            assertNull(storage.read(pos)); assertEquals(0, regionBytes(storage.root()));
        }
        try (var reopened = UnboundStorage.forDirectory(directory, true).orElseThrow()) { assertNull(reopened.read(new ChunkPos(2, 3))); }
    }

    @Test void dimensionsWithoutTrustedLogicalGeneratorRegistrationKeepEvenEmptyData() throws Exception {
        Path directory = scratch.resolve("dimensions/unbound/pristine_test/region");
        try (var storage = UnboundStorage.forDirectory(directory, true).orElseThrow()) {
            FrameRegistry.existing(directory.getParent()).commit(farFrame());
            storage.write(new ChunkPos(2, 3), chunk()); storage.sync();
            assertNotNull(storage.read(new ChunkPos(2, 3)));
        }
    }

    private static long regionBytes(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            long total = 0;
            for (Path p : paths.filter(p -> p.toString().endsWith(".ubr")).toList()) total += Files.size(p);
            return total;
        }
    }

    private static int dataVersion() { return SharedConstants.getGameVersion().getSaveVersion().getId(); }

    private static NbtCompound chunk() {
        var root = new NbtCompound();
        root.putInt("DataVersion", dataVersion()); root.putInt("xPos", 2); root.putInt("yPos", -4); root.putInt("zPos", 3);
        root.putLong("LastUpdate", 20); root.putLong("InhabitedTime", 0); root.putString("Status", "minecraft:full"); root.putBoolean("isLightOn", true);
        var sections = new NbtList(); var post = new NbtList();
        for (int y = -4; y < 20; y++) {
            var section = new NbtCompound(); section.putByte("Y", (byte) y);
            var states = new NbtCompound(); var blocks = new NbtList(); var air = new NbtCompound(); air.putString("Name", "minecraft:air"); blocks.add(air); states.put("palette", blocks);
            var biomes = new NbtCompound(); var biome = new NbtList(); biome.add(NbtString.of("minecraft:the_void")); biomes.put("palette", biome);
            section.put("block_states", states); section.put("biomes", biomes); sections.add(section); post.add(new NbtList());
        }
        root.put("sections", sections); root.put("PostProcessing", post);
        for (String key : List.of("block_entities", "block_ticks", "fluid_ticks")) root.put(key, new NbtList());
        var heightmaps = new NbtCompound();
        for (String name : List.of("OCEAN_FLOOR", "WORLD_SURFACE", "MOTION_BLOCKING", "MOTION_BLOCKING_NO_LEAVES")) heightmaps.putLongArray(name, new long[37]);
        root.put("Heightmaps", heightmaps);
        var structures = new NbtCompound(); structures.put("starts", new NbtCompound()); structures.put("References", new NbtCompound()); root.put("structures", structures);
        return root;
    }
}
