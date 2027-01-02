package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import io.netty.buffer.Unpooled;
import java.nio.file.Path;
import java.util.BitSet;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtByte;
import net.minecraft.nbt.NbtByteArray;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.light.ChunkLightingView;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GenerationLightSerializationTest {
    private static CountingSkyStorage limitedSky() {
        WorldgenSampling.registries();
        var storage = new CountingSkyStorage(null);
        ((CanonicalSkyDomain.Tracked)(Object)storage).unbound$skyDomain(CanonicalSkyDomain.Domain.amplified(0, 64));
        return storage;
    }

    @Test void darkRowsRetainInitializedSkySemanticsAcrossCopiesEditsAndClears() {
        var storage = limitedSky();
        for (int y : new int[]{-2, 5}) {
            var row = storage.create(ChunkSectionPos.asLong(-15, y, 100));
            var copy = row.copy();
            for (var layer : new ChunkNibbleArray[]{row, copy}) {
                assertFalse(layer.isUninitialized(), "native column enabling must never promote this row to sky 15");
                assertFalse(layer.isUninitialized(0));
                assertFalse(layer.isArrayUninitialized());
                for (int i = 0; i < 4096; i++) assertEquals(0, layer.get(i & 15, i >> 8, (i >> 4) & 15));
            }
            copy.set(0, 0, 0, 9);
            assertEquals(9, copy.copy().get(0, 0, 0));
            assertArrayEquals(new byte[2048], row.asByteArray());
            row.asByteArray()[0] = (byte)0xa3;
            assertEquals(10, row.get(1, 0, 0));
            assertEquals(9, copy.get(0, 0, 0));
            var untouched = storage.create(ChunkSectionPos.asLong(-15, y, 101));
            untouched.clear(15);
            assertTrue(untouched.isUninitialized(15));
            assertFalse(untouched.isUninitialized());
            assertEquals(15, untouched.copy().get(4, 7, 8));
            untouched.clear(0);
            assertTrue(untouched.isUninitialized());
            assertTrue(untouched.copy().isArrayUninitialized());
        }
    }

    @Test void creatingAndCopyingDarkSkyRowsDoesNotMaterializeTheWholeColumn() {
        var storage = limitedSky();
        var rows = new ChunkNibbleArray[4096];
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemoryEnabled()) return;
        long thread = Thread.currentThread().getId();
        long start = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < rows.length; i += 2) {
            rows[i] = storage.create(ChunkSectionPos.asLong(i >> 6, -2 - i % 64, -5));
            rows[i + 1] = rows[i].copy();
        }
        long bytes = allocation.getThreadAllocatedBytes(thread) - start;
        for (var row : rows) assertEquals(0, row.get(2, 6, 1));
        System.out.println("Dark layer allocation " + bytes);
        assertTrue(bytes < 1024 * 1024, "dark layers allocated " + bytes);
    }

    @Test void uniformEdgeShortcutRequiresDirectFullLightOnBothMatchingFaces() {
        WorldgenSampling.registries();
        ChunkProvider source = new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { return null; }
            @Override public BlockView getWorld() { return new BlockView() {
                @Override public int getBottomY() { return -64; }
                @Override public int getHeight() { return 384; }
                @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
                @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
                @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos pos) { return Blocks.AIR.getDefaultState().getFluidState(); }
            }; }
        };
        var sky = new ChunkSkyLightProvider(source);
        var pos = new ChunkPos(-2, 3);
        var lit = GenerationLightSerialization.publishedSky(sky, pos, 0);
        var section = ChunkSectionPos.from(pos, 0);
        sky.setSectionStatus(section, false);
        sky.enqueueSectionData(section.asLong(), new ChunkNibbleArray());
        while (sky.hasUpdates()) sky.doLightUpdates();
        var dark = GenerationLightSerialization.publishedSky(sky, pos, 0);
        assertTrue(lit.uniform(15)); assertTrue(dark.uniform(0));

        var height = HeightLimitView.create(-64, 384);
        var own = new ChunkSkyLight(height); var neighbor = new ChunkSkyLight(height);
        neighbor.set(15 + 7 * 16, 10);
        assertTrue(GenerationLightRestore.stableUniformFace(lit, lit, own, neighbor, 0, Direction.EAST),
                "the roof on the outer edge does not affect the shared east-west face");
        neighbor.set(7 * 16, 1);
        assertFalse(GenerationLightRestore.stableUniformFace(lit, lit, own, neighbor, 0, Direction.EAST),
                "a covered cell at the bottom row can require a decrease even with equally bright arrays");
        assertTrue(GenerationLightRestore.stableUniformFace(dark, dark, own, neighbor, 0, Direction.EAST));
        assertFalse(GenerationLightRestore.stableUniformFace(lit, dark, own, neighbor, 0, Direction.EAST));
        own.set(15 + 15 * 16, 1);
        assertFalse(GenerationLightRestore.stableUniformFace(lit, lit, own, neighbor, 0, Direction.SOUTH),
                "the shared south face includes its corner");
    }

    @Test void blockSectionsCopyPublishedValuesRatherThanQueuedImports() {
        WorldgenSampling.registries();
        ChunkProvider source = new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { return null; }
            @Override public BlockView getWorld() { return new BlockView() {
                @Override public int getBottomY() { return 0; }
                @Override public int getHeight() { return 64; }
                @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
                @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
                @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos pos) { return Blocks.AIR.getDefaultState().getFluidState(); }
            }; }
        };
        var lighting = new LightingProvider(source, true, false); var pos = ChunkSectionPos.from(0, 0, 0);
        lighting.setSectionStatus(pos, false);
        while (lighting.hasUpdates()) lighting.doLightUpdates();
        var gradient = new ChunkNibbleArray();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) gradient.set(x, y, z, (x + 3 * z + 5 * y) & 15);
        lighting.enqueueSectionData(LightType.BLOCK, pos, gradient);
        while (lighting.hasUpdates()) lighting.doLightUpdates();
        var view = lighting.get(LightType.BLOCK); var expected = new byte[2048]; var at = new BlockPos.Mutable();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int index = y * 256 + z * 16 + x;
            expected[index / 2] |= (byte)(view.getLightLevel(at.set(x, y, z)) << ((index & 1) * 4));
        }
        assertTrue(java.util.stream.IntStream.range(0, expected.length).anyMatch(i -> expected[i] != 0), "the installed native field is nonzero");
        lighting.enqueueSectionData(LightType.BLOCK, pos, new ChunkNibbleArray());
        byte[] saved = GenerationLightSerialization.effectiveSection(view, LightType.BLOCK, pos.toChunkPos(), 0);
        assertArrayEquals(expected, saved, "a later queued import is not the published native field");
        var snapshot = GenerationLightSerialization.snapshotSection(view, LightType.BLOCK, pos.toChunkPos(), 0);
        assertArrayEquals(expected, snapshot.asByteArray());
        snapshot.set(0, 0, 0, 12);
        saved[0] ^= 0x7f;
        assertArrayEquals(expected, GenerationLightSerialization.effectiveSection(view, LightType.BLOCK, pos.toChunkPos(), 0));
        assertArrayEquals(new byte[2048], GenerationLightSerialization.effectiveSection(view, LightType.BLOCK, new ChunkPos(40, -20), 0));
    }

    @Test void uniformSavesKeepAllLevelsAndLeaveOtherLayerTypesAlone() {
        for (String key : new String[]{"BlockLight", "SkyLight"}) {
            var section = new NbtCompound();
            for (int level = 0; level <= 15; level++) {
                var source = new ChunkNibbleArray(level);
                if (level == 0) {
                    assertFalse(GenerationLightSerialization.writeUniform(section, key, source));
                    assertFalse(section.contains(key));
                    continue;
                }
                var expected = new byte[ChunkNibbleArray.BYTES_LENGTH];
                java.util.Arrays.fill(expected, (byte)(level | level << 4));
                assertTrue(GenerationLightSerialization.writeUniform(section, key, source));
                byte[] first = section.getByteArray(key);
                assertArrayEquals(expected, first);
                first[0] = 0;
                assertTrue(source.isUninitialized(level));
                assertTrue(GenerationLightSerialization.writeUniform(section, key, source));
                assertArrayEquals(expected, section.getByteArray(key));
                source.set(0, 0, 0, 0);
                assertFalse(GenerationLightSerialization.writeUniform(section, key, source));
                assertArrayEquals(expected, section.getByteArray(key));
            }
            var custom = new ChunkNibbleArray(15) { };
            assertFalse(GenerationLightSerialization.writeUniform(section, key, custom));
            assertTrue(custom.isUninitialized(15));
        }
    }

    // ChunkSerializer.serialize, including the raw write after the mixin declines.
    private static void saveSky(NbtCompound section, ChunkNibbleArray layer) {
        if (!layer.isUninitialized() && !GenerationLightSerialization.writeUniform(section, "SkyLight", layer))
            section.putByteArray("SkyLight", layer.asByteArray());
    }

    @Test void savingInitializedDarkSectionsDoesNotExpandTheLiveRows() {
        var storage = limitedSky();
        var rows = new ChunkNibbleArray[1024];
        var tags = new NbtCompound[rows.length];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = storage.create(ChunkSectionPos.asLong(i >> 6, -2 - i % 64, -5));
            tags[i] = new NbtCompound();
        }
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        for (int pass = 0; pass < 128; pass++) saveSky(new NbtCompound(), rows[0].copy());
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < rows.length; i++) saveSky(tags[i], rows[i]);
        long allocation = bean.getCurrentThreadAllocatedBytes() - before;
        System.out.println("UNBOUND_SAVE_DARK bytes=" + allocation);
        assertTrue(allocation < 256L * rows.length, "dark saves allocated " + allocation);
        byte[] zero = new byte[ChunkNibbleArray.BYTES_LENGTH];
        for (int i = 0; i < rows.length; i++) {
            assertFalse(rows[i].isUninitialized());
            assertEquals(rows[i].getClass(), rows[i].copy().getClass(), "saved live layer expanded");
            assertTrue(GenerationLightSerialization.isUniformLightTag(tags[i].get("SkyLight")));
            assertArrayEquals(zero, tags[i].getByteArray("SkyLight"));
        }
    }

    @Test void initializedSkySavesOwnTheirBytesAcrossLiveAndQueuedChanges() {
        var storage = limitedSky();
        var row = storage.create(ChunkSectionPos.asLong(1, -8, 2));
        var first = new NbtCompound();
        var second = new NbtCompound();
        saveSky(first, row);
        saveSky(second, row);
        first.getByteArray("SkyLight")[0] = 12;
        assertEquals(0, row.get(0, 0, 0));
        byte[] exposed = row.asByteArray();
        assertFalse(GenerationLightSerialization.writeUniform(new NbtCompound(), "SkyLight", row));
        exposed[0] = 7;
        assertEquals(0, second.getByteArray("SkyLight")[0]);
        var changed = new NbtCompound();
        saveSky(changed, row);
        assertEquals(7, changed.getByteArray("SkyLight")[0]);
        var copy = storage.create(ChunkSectionPos.asLong(2, -8, 2)).copy();
        copy.set(0, 0, 0, 11);
        assertFalse(GenerationLightSerialization.writeUniform(new NbtCompound(), "SkyLight", copy));
        copy.clear(15);
        var bright = new NbtCompound();
        saveSky(bright, copy);
        assertEquals((byte)0xff, bright.getByteArray("SkyLight")[0]);
        copy.clear(0);
        var omitted = new NbtCompound();
        saveSky(omitted, copy);
        assertFalse(omitted.contains("SkyLight"));
    }

    @Test void queuedDarkSkySurvivesAPagerReopenBesideEditedLight(@TempDir Path root) throws Exception {
        var storage = limitedSky();
        var pos = new ChunkPos(-2, 3);
        var path = root.resolve("dimensions/unbound/sky/region");
        var column = new NbtCompound();
        column.putInt("xPos", pos.x);
        column.putInt("zPos", pos.z);
        column.putString("Status", "minecraft:light");
        column.putBoolean("isLightOn", true);
        var sections = new NbtList();
        column.put("sections", sections);
        for (int y = -8; y < -4; y++) {
            var row = storage.create(ChunkSectionPos.asLong(pos.x, y, pos.z));
            var section = new NbtCompound();
            section.putByte("Y", (byte)y);
            saveSky(section, row);
            row.set(0, 0, 0, 13);
            sections.add(section);
        }
        sections.getCompound(1).getByteArray("SkyLight")[2047] = 5;
        try {
            try (var writer = UnboundStorage.forDirectory(path, true).orElseThrow()) {
                writer.write(pos, column);
            }
            FrameRegistry.reset();
            try (var reader = UnboundStorage.forDirectory(path, true).orElseThrow()) {
                var saved = reader.read(pos).getList("sections", NbtElement.COMPOUND_TYPE);
                assertEquals(4, saved.size());
                for (int i = 0; i < saved.size(); i++) {
                    var bytes = new byte[2048];
                    if (i == 1) bytes[2047] = 5;
                    assertEquals(i - 8, saved.getCompound(i).getByte("Y"));
                    assertArrayEquals(bytes, saved.getCompound(i).getByteArray("SkyLight"));
                }
            }
        } finally { FrameRegistry.reset(); }
    }

    @Test void fullSkySavesAvoidPerSectionByteArraysOnRepeatedPasses() {
        var source = new ChunkNibbleArray(15);
        var section = new NbtCompound();
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean alloc) || !alloc.isThreadAllocatedMemoryEnabled()) return;
        for (int i = 0; i < 128; i++) GenerationLightSerialization.writeUniform(section, "SkyLight", source);
        long thread = Thread.currentThread().getId(), before = alloc.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 1024; i++) GenerationLightSerialization.writeUniform(section, "SkyLight", source);
        long allocated = alloc.getThreadAllocatedBytes(thread) - before;
        assertTrue(allocated < 1024L * 256, "repeated saves allocated " + allocated + " bytes");
        assertTrue(source.isUninitialized(15));
        assertEquals(2048, section.getByteArray("SkyLight").length);
    }

    @Test void queuedUniformLightCopiesStaySmallAndDetachOnEveryByteEscape() throws Exception {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 256), biomes, null);
        chunk.setLightOn(true);
        ChunkProvider source = new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { return null; }
            @Override public BlockView getWorld() { return chunk; }
        };
        var lighting = new LightingProvider(source, true, true);
        var nbt = new NbtCompound();
        nbt.putBoolean("isLightOn", true);
        GenerationLightSerialization.canonicalize(true, true, lighting, chunk, nbt);
        var sections = nbt.getList("sections", NbtElement.COMPOUND_TYPE);
        assertEquals(18, sections.size());
        for (String key : new String[]{"BlockLight", "SkyLight"}) {
            var tag = (NbtByteArray)sections.getCompound(0).get(key);
            var expected = new byte[2048];
            if (key.equals("SkyLight")) java.util.Arrays.fill(expected, (byte)0xff);
            var vanilla = new NbtByteArray(expected);
            assertEquals(vanilla, tag);
            assertEquals(tag, vanilla);
            assertEquals(vanilla.hashCode(), tag.hashCode());
            var copies = new NbtByteArray[512];
            var bean = java.lang.management.ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean alloc && alloc.isThreadAllocatedMemoryEnabled()) {
                long id = Thread.currentThread().getId();
                for (int i = 0; i < 32; i++) copies[i] = (NbtByteArray)tag.copy();
                long before = alloc.getThreadAllocatedBytes(id);
                for (int i = 0; i < copies.length; i++) copies[i] = (NbtByteArray)tag.copy();
                long bytes = alloc.getThreadAllocatedBytes(id) - before;
                System.out.println(key + " queued copy allocation " + bytes);
                assertTrue(bytes < copies.length * 256L, key + " allocated " + bytes);
            }
            var writable = (NbtByteArray)tag.copy();
            writable.getByteArray()[0] = 8;
            assertEquals(8, writable.get(0).byteValue());
            var edited = (NbtByteArray)tag.copy();
            edited.set(1, NbtByte.of((byte)7));
            assertTrue(edited.setElement(2, NbtByte.of((byte)6)));
            assertEquals(7, edited.getByteArray()[1]);
            assertEquals(6, edited.getByteArray()[2]);
            assertEquals(edited, edited.copy());
            var resized = (NbtByteArray)tag.copy();
            assertTrue(resized.addElement(1, NbtByte.of((byte)3)));
            assertEquals(2049, resized.getByteArray().length);
            assertEquals(3, resized.remove(1).byteValue());
            resized.clear();
            assertEquals(0, resized.getByteArray().length);
            var scanned = (NbtByteArray)tag.copy();
            scanned.doAccept(new net.minecraft.nbt.scanner.NbtCollector() {
                @Override public Result visitByteArray(byte[] value) { value[3] = 5; return Result.CONTINUE; }
            });
            assertEquals(5, scanned.get(3).byteValue());
            var buffer = new java.io.ByteArrayOutputStream();
            var written = (NbtByteArray)tag.copy();
            written.write(new java.io.DataOutputStream(buffer) {
                @Override public void write(byte[] value, int off, int len) throws java.io.IOException {
                    super.write(value, off, len);
                    value[off] = 4;
                }
            });
            var input = new java.io.DataInputStream(new java.io.ByteArrayInputStream(buffer.toByteArray()));
            assertEquals(expected.length, input.readInt());
            assertArrayEquals(expected, input.readAllBytes());
            assertEquals(vanilla, tag);
            assertEquals(vanilla, sections.getCompound(1).get(key));
            assertNotSame(tag.getByteArray(), sections.getCompound(1).getByteArray(key));
        }
    }

    @Test void publishedSkyCopiesEffectiveSectionsWithoutVoxelQueries() throws ReflectiveOperationException {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 256), biomes, null);
        chunk.setLightOn(true);
        ChunkProvider source = new ChunkProvider() {
            @Override public LightSourceView getChunk(int x, int z) { return null; }
            @Override public BlockView getWorld() { return new BlockView() {
                @Override public int getBottomY() { return 0; }
                @Override public int getHeight() { return 256; }
                @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
                @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
                @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos pos) { return Blocks.AIR.getDefaultState().getFluidState(); }
            }; }
        };
        var storage = new CountingSkyStorage(source);
        var constructor = ChunkSkyLightProvider.class.getDeclaredConstructor(ChunkProvider.class, SkyLightStorage.class);
        constructor.setAccessible(true);
        var sky = constructor.newInstance(source, storage);
        var lighting = new LightingProvider(source, false, false) {
            @Override public ChunkLightingView get(LightType type) { return type == LightType.SKY ? sky : super.get(type); }
        };
        sky.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), 0), false);
        sky.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), 3), false);
        while (sky.hasUpdates()) sky.doLightUpdates();
        var gradient = new ChunkNibbleArray();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            gradient.set(x, y, z, (x + 3 * z + 5 * y) & 15);
        sky.enqueueSectionData(ChunkSectionPos.from(chunk.getPos(), 0).asLong(), gradient);
        while (sky.hasUpdates()) sky.doLightUpdates();
        assertSerializedMatchesNative(chunk, lighting, sky, storage);
        // A queued stale dark layer must not replace the published top-column SKY=15 rule.
        sky.enqueueSectionData(ChunkSectionPos.from(chunk.getPos(), 9).asLong(), new ChunkNibbleArray());
        assertSerializedMatchesNative(chunk, lighting, sky, storage);
        ((dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.Tracked)(Object)storage).unbound$skyDomain(
                dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.Domain.amplified(0, 64));
        assertSerializedMatchesNative(chunk, lighting, sky, storage);
        var darkPos = ChunkSectionPos.from(chunk.getPos(), 8);
        sky.setSectionStatus(darkPos, false);
        while (sky.hasUpdates()) sky.doLightUpdates();
        var live = sky.getLightSection(darkPos);
        var saved = new NbtCompound();
        saveSky(saved, live);
        var mask = new BitSet();
        mask.set(8 - lighting.getBottomY());
        var packet = new LightData(chunk.getPos(), lighting, mask, new BitSet());
        var buffer = new PacketByteBuf(Unpooled.buffer());
        try {
            packet.write(buffer);
            var decoded = new LightData(buffer, chunk.getPos().x, chunk.getPos().z);
            assertEquals(0, buffer.readableBytes());
            assertEquals(mask, decoded.getInitedSky());
            assertTrue(decoded.getUninitedSky().isEmpty());
            assertEquals(1, decoded.getSkyNibbles().size());
            assertArrayEquals(new byte[2048], decoded.getSkyNibbles().get(0));
            packet.getSkyNibbles().get(0)[0] = 7;
            assertEquals(0, live.get(0, 0, 0));
            assertEquals(0, saved.getByteArray("SkyLight")[0]);
            assertEquals(live.getClass(), live.copy().getClass());
        } finally { buffer.release(); }
        sky.setSectionStatus(darkPos, true);
        sky.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), 0), true);
        sky.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), 3), true);
        while (sky.hasUpdates()) sky.doLightUpdates();
        assertSerializedMatchesNative(chunk, lighting, sky, storage);
    }

    private static void assertSerializedMatchesNative(ProtoChunk chunk, LightingProvider lighting, ChunkSkyLightProvider sky, CountingSkyStorage storage) {
        byte[][] expected = new byte[lighting.getTopY() - lighting.getBottomY()][];
        var position = new BlockPos.Mutable();
        for (int section = lighting.getBottomY(); section < lighting.getTopY(); section++) {
            byte[] bytes = expected[section - lighting.getBottomY()] = new byte[2048];
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int at = y * 256 + z * 16 + x;
                int value = sky.getLightLevel(position.set(x, section * 16 + y, z));
                bytes[at / 2] |= (byte)(value << ((at & 1) * 4));
            }
        }
        storage.queries = 0;
        var nbt = new NbtCompound(); nbt.putBoolean("isLightOn", true);
        GenerationLightSerialization.canonicalize(true, true, lighting, chunk, nbt);
        for (var element : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)element;
            int ySection = section.getByte("Y");
            var expectedSection = expected[ySection - lighting.getBottomY()];
            assertArrayEquals(expectedSection, section.getByteArray("SkyLight"));
            var snapshot = GenerationLightSerialization.snapshotSection(sky, LightType.SKY, chunk.getPos(), ySection);
            assertArrayEquals(expectedSection, snapshot.copy().asByteArray());
            // Edge repair borrows the same section without copying and reads only the four faces.
            var borrowed = GenerationLightSerialization.publishedSky(sky, chunk.getPos(), ySection);
            for (int y = 0; y < 16; y++) for (int lateral = 0; lateral < 16; lateral++) {
                assertBorrowedLight(expectedSection, borrowed, 0, y, lateral);
                assertBorrowedLight(expectedSection, borrowed, 15, y, lateral);
                assertBorrowedLight(expectedSection, borrowed, lateral, y, 0);
                assertBorrowedLight(expectedSection, borrowed, lateral, y, 15);
            }
        }
        assertEquals(0, storage.queries, "native published section semantics must replace per-voxel SKY lookups");
    }

    private static void assertBorrowedLight(byte[] expected, GenerationLightSerialization.PublishedSky light, int x, int y, int z) {
        int index = y * 256 + z * 16 + x;
        assertEquals((expected[index / 2] >>> ((index & 1) * 4)) & 15, light.get(x, y, z));
    }

    private static final class CountingSkyStorage extends SkyLightStorage {
        int queries;
        CountingSkyStorage(ChunkProvider source) { super(source); }
        ChunkNibbleArray create(long key) { return createSection(key); }
        @Override protected int getLight(long pos) { queries++; return super.getLight(pos); }
    }
}
