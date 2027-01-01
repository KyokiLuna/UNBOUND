package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.simulation.SimulationCatchUp;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.Bootstrap;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalWindowStorageTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final int BOTTOM = -256, HEIGHT = 512;
    @TempDir Path directory;
    @BeforeAll static void gameVersion() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }

    @Test void pagerCompressionLeavesUniformTagsSharedAndEmitsTheSameBytes() throws Exception {
        var source = new NbtCompound();
        var sections = new NbtList();
        for (int y = -128; y < 128; y++) {
            var section = new NbtCompound();
            section.putByte("Y", (byte)y);
            assertTrue(dev.kyoki.unbound.worldgen.GenerationLightSerialization.writeUniform(
                    section, "SkyLight", new net.minecraft.world.chunk.ChunkNibbleArray(15)));
            sections.add(section);
        }
        source.put("sections", sections);
        // Detached tags may have been edited or resized. Never replace their actual content.
        sections.getCompound(0).getByteArray("SkyLight")[13] = 5;
        ((net.minecraft.nbt.NbtByteArray)sections.getCompound(1).get("SkyLight")).remove(0);
        var legacy = new java.io.ByteArrayOutputStream(4096);
        try (var out = new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                new java.util.zip.DeflaterOutputStream(legacy)))) {
            net.minecraft.nbt.NbtIo.write(source.copy(), out);
        }
        for (int i = 0; i < 4; i++) NbtPayload.encode(source.copy());
        // Compare like-for-like copies because compound iteration order can change on copy.
        source = source.copy();
        sections = source.getList("sections", NbtElement.COMPOUND_TYPE);
        var alloc = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(alloc.isThreadAllocatedMemoryEnabled());
        long id = Thread.currentThread().getId();
        long before = alloc.getThreadAllocatedBytes(id);
        byte[] encoded = NbtPayload.encode(source);
        long bytes = alloc.getThreadAllocatedBytes(id) - before;
        assertArrayEquals(legacy.toByteArray(), encoded);
        assertEquals(source, NbtPayload.decode(encoded));
        assertEquals(5, NbtPayload.decode(encoded).getList("sections", NbtElement.COMPOUND_TYPE)
                .getCompound(0).getByteArray("SkyLight")[13]);
        var previous = source.copy();
        sections.getCompound(2).getByteArray("SkyLight")[0] = 1;
        assertEquals(previous, NbtPayload.decode(encoded));
        assertEquals(-1, sections.getCompound(3).getByteArray("SkyLight")[0]);
        System.out.println("Uniform payload allocated " + bytes);
        assertTrue(bytes < 128 * 1024, "pager expanded 254 uniform arrays, allocated " + bytes);
    }

    @Test void bufferedPayloadRemainsCompatibleWithPreviousUnbufferedZlibRecords() throws Exception {
        var nbt = new NbtCompound();
        var sections = new NbtList();
        var random = new java.util.Random(17);
        for (int i = 0; i < 96; i++) {
            var section = new NbtCompound();
            section.putByte("Y", (byte)(i - 48));
            var light = new byte[2048]; random.nextBytes(light); section.putByteArray("SkyLight", light);
            var ticks = new NbtList();
            for (int j = 0; j < 64; j++) ticks.add(net.minecraft.nbt.NbtShort.of((short)random.nextInt()));
            section.put("PostProcessing", ticks); sections.add(section);
        }
        nbt.put("sections", sections);
        var legacy = new java.io.ByteArrayOutputStream();
        try (var out = new java.io.DataOutputStream(new java.util.zip.DeflaterOutputStream(legacy))) {
            net.minecraft.nbt.NbtIo.write(nbt, out);
        }
        var encoded = NbtPayload.encode(nbt);
        try (var in = new java.io.DataInputStream(new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(encoded)))) {
            assertEquals(nbt, net.minecraft.nbt.NbtIo.read(in));
        }
        assertEquals(nbt, NbtPayload.decode(legacy.toByteArray()));
        var scanned = new net.minecraft.nbt.scanner.NbtCollector();
        NbtPayload.scan(encoded, scanned);
        assertEquals(nbt, scanned.getRoot());
    }

    @Test void independentPageStreamsShareAnInflaterEvenAfterMalformedInput() throws Exception {
        var first = new NbtCompound(); first.putByteArray("SkyLight", new byte[2048]);
        var second = new NbtCompound(); second.putString("owner", "another section");
        byte[] firstRecord = NbtPayload.encode(first), secondRecord = NbtPayload.encode(second);
        try (var reader = new NbtPayload.Reader()) {
            var decoded = reader.decode(firstRecord);
            assertEquals(first, decoded);
            decoded.getByteArray("SkyLight")[0] = 1;
            assertThrows(IOException.class, () -> reader.decode(new byte[]{1, 2, 3, 4}));
            assertEquals(second, reader.decode(secondRecord));
            assertEquals(first, reader.decode(firstRecord));
        }
    }

    @Test void headerCopiesRetainedMetadataIndependentlyWithoutCopyingDiscardedSectionContainersOrReceipts() throws Exception {
        Path dimension = fresh("retained-header"); var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3);
        var root = terrain(pos, "minecraft:stone", 100);
        var custom = new NbtCompound(); custom.putByteArray("bytes", new byte[]{3, 7});
        var nested = new NbtList(); var item = new NbtCompound(); item.putLongArray("values", new long[]{11, 13}); nested.add(item);
        custom.put("nested", nested); root.put("custom_header", custom);
        root.putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson(dimension));
        dev.kyoki.unbound.frame.StorageTranslation.stamp(root, pos.x, pos.z);
        root.putLong(SimulationCatchUp.TIME_TAG, 100); root.putInt(SimulationCatchUp.SPEED_TAG, 3);
        root.put(dev.kyoki.unbound.simulation.CanonicalPageSimulation.PAGES_TAG, new NbtList());
        root.put("unbound_heightmap_cache", new NbtCompound()); root.put("Sections", new NbtCompound()); root.put("Entities", new NbtList());
        var stamped = CanonicalIngressStamp.capture(root, frame);
        var ingressCopy = stamped.copy();
        assertEquals(frame, CanonicalIngressStamp.source(frame.movedPages(1), ingressCopy), "native ingress copying must retain the exact immutable receipt");
        assertNotSame(stamped.getCompound("custom_header"), ingressCopy.getCompound("custom_header"));
        NbtList sections = new NbtList() {
            @Override public NbtList copy() { throw new AssertionError("A discarded native container must not be copied into the column header"); }
        };
        for (NbtElement section : stamped.getList("sections", NbtElement.COMPOUND_TYPE)) sections.add(section);
        stamped.put("sections", sections);
        try (var storage = open(dimension, "region")) {
            var field = UnboundStorage.class.getDeclaredField("sections"); field.setAccessible(true);
            var owner = (CanonicalWindowStorage)field.get(storage);
            var split = CanonicalWindowStorage.class.getDeclaredMethod("split", FrameState.class, ChunkPos.class, NbtCompound.class);
            split.setAccessible(true); Object parts = split.invoke(owner, frame, pos, stamped);
            var headerAccessor = parts.getClass().getDeclaredMethod("header"); headerAccessor.setAccessible(true);
            var header = (NbtCompound)headerAccessor.invoke(parts);
            assertEquals(NbtCompound.class, header.getClass(), "ingress receipts must end at actor admission rather than propagate to every page header");
            for (String excluded : new String[]{"sections", "block_entities", "entities", "block_ticks", "fluid_ticks", "PostProcessing",
                    "Heightmaps", "CarvingMasks", "structures", "Sections", "Entities", "unbound_heightmap_cache",
                    CanonicalTickMetadata.STORAGE_FRAME, dev.kyoki.unbound.frame.StorageTranslation.STAMP,
                    dev.kyoki.unbound.simulation.CanonicalPageSimulation.PAGES_TAG, SimulationCatchUp.TIME_TAG, SimulationCatchUp.SPEED_TAG})
                assertFalse(header.contains(excluded), "not a retained common field: " + excluded);
            assertEquals("minecraft:full", header.getString("Status")); assertEquals(100, header.getLong("LastUpdate"));
            stamped.getCompound("custom_header").getByteArray("bytes")[0] = 99;
            stamped.getCompound("custom_header").getList("nested", NbtElement.COMPOUND_TYPE).getCompound(0).getLongArray("values")[0] = 99;
            assertArrayEquals(new byte[]{3, 7}, header.getCompound("custom_header").getByteArray("bytes"));
            assertArrayEquals(new long[]{11, 13}, header.getCompound("custom_header").getList("nested", NbtElement.COMPOUND_TYPE).getCompound(0).getLongArray("values"));
            assertFalse(stamped.getCompound(CanonicalSkyBoundary.TAG).contains(CanonicalSkyBoundary.OWNER), "binding copied boundary metadata must not mutate the captured input");
            assertTrue(header.getCompound(CanonicalSkyBoundary.TAG).contains(CanonicalSkyBoundary.OWNER));
        }
    }

    @Test void overlappingWindowsRetainOneEditedOwnerAndNeverLoadUnknownTerrainAsAir() throws Exception {
        Path dimension = fresh("overlap");
        FrameState before = FrameState.zero(SPACE), after = before.movedPages(1);
        ChunkPos pos = new ChunkPos(2, -3);
        try (var store = open(dimension, "region")) {
            assertNull(store.read(pos));
            store.write(pos, terrain(pos, "minecraft:gold_block", 100));
            store.sync();
            assertEquals("minecraft:gold_block", block(store.inspect(before, pos).nbt(), 8));
            assertTrue(store.inspect(before, pos).needsLighting(), "a synthetic lit flag without completed-stage authority is not admission evidence");
            var unknown = store.inspect(after, pos);
            assertTrue(unknown.anyStored());
            assertFalse(unknown.ready());
            assertEquals(16, unknown.missingSections().size());
            FrameRegistry.forDimension(dimension, SPACE).commit(after);
            assertThrows(UnboundStorage.IncompleteWindowException.class, () -> store.read(pos));
            var prepared = store.prepareMerge(after, pos, terrain(pos, "minecraft:stone", 100));
            assertTrue(prepared.needsLighting(), "overlap lighting must pass a native reconciliation before admission");
            assertEquals("minecraft:gold_block", block(prepared.nbt(), -8));
            assertEquals("minecraft:stone", block(prepared.nbt(), 8));
            section(prepared.nbt(), -8).getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE)
                    .getCompound(0).putString("Name", "minecraft:diamond_block");
            // This unit checks persistence layout; the coordinator separately must await the real native light future.
            prepared.nbt().putBoolean("isLightOn", true);
            completeLayoutAuthority(store, after, pos, prepared.nbt()); store.publishPrepared(after, pos, prepared.nbt());
            store.sync();
        }
        try (var store = open(dimension, "region")) {
            assertEquals("minecraft:diamond_block", block(store.read(pos), -8));
            var oldView = store.inspect(before, pos);
            assertEquals("minecraft:diamond_block", block(oldView.nbt(), 8), "the edited overlap has one owner across frames and restart");
            assertEquals("minecraft:gold_block", block(oldView.nbt(), -8), "nonoverlapping old pages survive");
            assertTrue(oldView.needsLighting(), "a mixed saved-window light boundary is explicit preparation work");
        }
    }

    @Test void lightWitnessesCheckAllNineExactOwnersAndIgnoreMetadataOnlyPublications() throws Exception {
        Path dimension = fresh("light-witnesses"); var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var frame = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        var center = new ChunkPos(20, 20); NbtCompound durable;
        try (var store = open(dimension, "region")) {
            var absent = store.captureSkyWitnesses(frame, center);
            assertTrue(store.validateSkyWitnesses(frame, center, absent));
            var admittedSources = store.validatedSkyWitnesses(frame, center, absent).orElseThrow();
            assertEquals(9, admittedSources.size());
            assertThrows(UnsupportedOperationException.class, admittedSources::clear);
            for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
                var source = new ChunkPos(x, z);
                assertEquals(store.columnRevisions(frame, source), admittedSources.get(frame.origin().chunkKey(
                        new dev.kyoki.unbound.spatial.PhysicalChunkPosition(x, z))),
                        "the lease receives the same exact durable versions checked by this invocation");
            }
            assertFalse(store.validateSkyWitnesses(frame, new ChunkPos(21, 20), absent), "equal zero revisions do not substitute for full owners");
            var duplicate = absent.copy();
            duplicate.getList("columns", NbtElement.COMPOUND_TYPE).set(1, duplicate.getList("columns", NbtElement.COMPOUND_TYPE).getCompound(0).copy());
            assertFalse(store.validateSkyWitnesses(frame, center, duplicate));
            assertTrue(store.validatedSkyWitnesses(frame, center, duplicate).isEmpty());
            var malformed = absent.copy(); malformed.getList("columns", NbtElement.COMPOUND_TYPE).getCompound(0).remove("sky");
            assertFalse(store.validateSkyWitnesses(frame, center, malformed));
            store.writeCaptured(frame, new ChunkPos(100, 100), terrain(new ChunkPos(100, 100), "minecraft:stone", 100));
            assertTrue(store.validateSkyWitnesses(frame, center, absent), "unrelated columns do not invalidate this source chart");
            var nativeSnapshot = terrain(center, "minecraft:stone", 100);
            store.writeCaptured(frame, center, nativeSnapshot);
            assertFalse(store.validateSkyWitnesses(frame, center, absent), "an unproven first body publication is a source change");
            assertTrue(store.inspect(frame, new ChunkPos(21, 20)).anyStored(), "a saved in-window neighboring edit cannot use a pristine source-light import");
            var saved = store.captureSkyWitnesses(frame, center);
            nativeSnapshot.putLong("LastUpdate", 200); nativeSnapshot.putLong(SimulationCatchUp.TIME_TAG, 200);
            store.writeCaptured(frame, center, nativeSnapshot);
            assertTrue(store.validateSkyWitnesses(frame, center, saved), "clock/header/body revisions do not change exact geometry or SKY authority");
            var neighbor = new ChunkPos(19, 21);
            store.writeCaptured(frame, neighbor, terrain(neighbor, "minecraft:glowstone", 100));
            assertFalse(store.validateSkyWitnesses(frame, center, saved), "all eight neighboring source owners are checked");
            assertTrue(store.validatedSkyWitnesses(frame, center, saved).isEmpty());
            assertEquals(9, admittedSources.size(), "later edits cannot mutate an earlier admitted source snapshot");
            durable = store.captureSkyWitnesses(frame, center); store.sync();
        }
        try (var store = open(dimension, "region")) {
            assertTrue(store.validateSkyWitnesses(frame, center, durable), "paged symbolic owners and stable source revisions survive reopen");
        }
    }

    @Test void freshNineColumnBaselinePublicationInAnyOrderReopensWithoutRelightingAndEditsInvalidateIt() throws Exception {
        Path dimension = fresh("fresh-nine"); var frame = FrameState.zero(SPACE); var center = new ChunkPos(20, 20);
        var snapshots = new java.util.LinkedHashMap<ChunkPos, NbtCompound>();
        try (var store = open(dimension, "region")) {
            // Every proof is captured before any first publication, as with native concurrent LIGHT.
            for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
                var pos = new ChunkPos(x, z); var root = terrain(pos, "minecraft:stone", 100);
                completeLayoutAuthority(store, frame, pos, root);
                root.getCompound(CanonicalSkyLight.TAG).put("fresh_baseline", uniformBaseline(root, 16));
                snapshots.put(pos, root);
            }
            var order = new java.util.ArrayList<>(snapshots.keySet()); java.util.Collections.reverse(order);
            for (var pos : order) store.writeCaptured(frame, pos, snapshots.get(pos));
            for (var pos : order) {
                assertEquals(new java.util.UUID(0, 0), store.columnRevisions(frame, pos).geometry());
                assertEquals(new java.util.UUID(0, 0), store.columnRevisions(frame, pos).sky());
                assertTrue(store.inspect(frame, pos).ready(), "a neighboring first baseline save must not stale zero-revision LIGHT witnesses");
            }
            store.sync();
        }
        try (var store = open(dimension, "region")) {
            for (var pos : snapshots.keySet()) {
                var ready = store.inspect(frame, pos);
                assertTrue(ready.ready(), "persisted baseline-only coverage is ready without invoking generation or LIGHT");
                assertFalse(ready.nbt().getCompound(CanonicalSkyLight.TAG).contains("fresh_baseline"));
                for (var metadata : ready.pageMetadata().values()) assertFalse(metadata.contains(CanonicalSkyLight.TAG), "one authority belongs in the column header");
            }
            var unchanged = store.inspect(frame, center).nbt(); unchanged.putLong("LastUpdate", 200);
            store.writeCaptured(frame, center, unchanged);
            assertTrue(store.inspect(frame, center).ready(), "metadata-only autosaves preserve source revisions");
            var edited = store.inspect(frame, center).nbt();
            section(edited, 0).getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:diamond_block");
            store.writeCaptured(frame, center, edited);
            assertNotEquals(new java.util.UUID(0, 0), store.columnRevisions(frame, center).geometry());
            for (var pos : snapshots.keySet()) assertTrue(store.inspect(frame, pos).needsLighting(), "a real input edit invalidates the center and eight neighbor proofs");
        }
    }

    @Test void savedNativeHeightmapsReuseOnlyTheirExactCompleteSnapshotWindowAcrossRestartAndHorizontalFrames() throws Exception {
        Path dimension = fresh("heightmap-window"); var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var before = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge, 7);
        var after = before.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        var sourcePos = new ChunkPos(2, -3); var movedPos = new ChunkPos(2 - FrameConstants.SECTOR_CHUNKS, -3);
        var saved = terrain(sourcePos, "minecraft:stone", 100); var heights = nativeStoneHeightmaps();
        saved.put("Heightmaps", heights.copy());
        try (var store = open(dimension, "region")) { store.writeCaptured(before, sourcePos, saved); store.sync(); }
        try (var store = open(dimension, "region")) {
            var same = store.inspect(before, sourcePos);
            assertEquals(heights, same.nbt().getCompound("Heightmaps"), "saved native arrays survive exact-window reload");
            assertTrue(same.pageMetadata().values().stream().noneMatch(value -> value.contains("Heightmaps") || value.contains("unbound_heightmap_cache")),
                    "native heightmaps have one column owner rather than a copy per section");
            assertEquals(heights, store.inspect(after, movedPos).nbt().getCompound("Heightmaps"), "horizontal chart translation retains the same logical column/window");
            same.nbt().getCompound("Heightmaps").getLongArray("WORLD_SURFACE")[0] ^= 1;
            assertEquals(heights, store.inspect(before, sourcePos).nbt().getCompound("Heightmaps"), "each admitted native recipient owns its packed arrays");
            var shifted = before.movedPages(1);
            var fresh = terrain(sourcePos, "minecraft:stone", 200); fresh.put("Heightmaps", heights.copy());
            assertFalse(store.prepareMerge(shifted, sourcePos, fresh).nbt().contains("Heightmaps"), "a mixed overlap must derive heightmaps from the actual merged geometry");
            store.writeCaptured(shifted, sourcePos, fresh);
            assertEquals(heights, store.inspect(shifted, sourcePos).nbt().getCompound("Heightmaps"));
            assertFalse(store.inspect(before, sourcePos).nbt().contains("Heightmaps"), "a complete old window cannot reuse the later window's encoded heights");
        }
    }

    @Test void savedHeightmapsWithoutNativePackedShapeAreIgnoredAndOwnedBoundariesOverrideHeaderHalos() throws Exception {
        Path dimension = fresh("heightmap-fallback"); var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3);
        try (var store = open(dimension, "region")) {
            var malformed = terrain(pos, "minecraft:stone", 100); var heights = new NbtCompound();
            heights.putLongArray("WORLD_SURFACE", new long[]{1}); malformed.put("Heightmaps", heights);
            store.writeCaptured(frame, pos, malformed);
            assertFalse(store.inspect(frame, pos).nbt().contains("Heightmaps"), "uncertain derived data uses native reconstruction");
            store.writeCaptured(frame.movedPages(-1), pos, terrain(pos, "minecraft:gold_block", 200));
            store.writeCaptured(frame.movedPages(1), pos, terrain(pos, "minecraft:diamond_block", 300));
            var read = store.inspect(frame, pos).nbt().getCompound(CanonicalSkyBoundary.TAG);
            assertEquals("minecraft:diamond_block", read.getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name"));
            assertEquals("minecraft:gold_block", read.getCompound(CanonicalSkyBoundary.LOWER_BLOCKS).getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name"));
        }
    }

    @Test void changedOrIncompleteFreshBaselineCannotCertifyAnUnknownFirstBody() throws Exception {
        Path dimension = fresh("changed-baseline"); var frame = FrameState.zero(SPACE); var pos = new ChunkPos(20, 20);
        try (var store = open(dimension, "region")) {
            var root = terrain(pos, "minecraft:stone", 100); completeLayoutAuthority(store, frame, pos, root);
            root.getCompound(CanonicalSkyLight.TAG).put("fresh_baseline", uniformBaseline(root, 16));
            section(root, 0).getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:diamond_block");
            store.writeCaptured(frame, pos, root);
            assertTrue(store.inspect(frame, pos).needsLighting());
            assertNotEquals(new java.util.UUID(0, 0), store.columnRevisions(frame, pos).geometry());
            var other = new ChunkPos(100, 100); var partial = terrain(other, "minecraft:stone", 100);
            completeLayoutAuthority(store, frame, other, partial);
            var certificate = uniformBaseline(partial, 16); certificate.getList("sections", NbtElement.COMPOUND_TYPE).remove(0);
            partial.getCompound(CanonicalSkyLight.TAG).put("fresh_baseline", certificate);
            store.writeCaptured(frame, other, partial);
            assertTrue(store.inspect(frame, other).needsLighting());
            assertNotEquals(new java.util.UUID(0, 0), store.columnRevisions(frame, other).geometry());
        }
    }

    @Test void symbolicCapturedFrameWritesAndPositionBearingRecordsProjectAcrossAllAxes() throws Exception {
        Path dimension = fresh("symbolic");
        var far = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var before = new FrameState(new SimulationOrigin(SPACE, far, far.negate()), far.negate(), 7);
        var after = before.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        var a = new ChunkPos(2, -3);
        var b = new ChunkPos(a.x - FrameConstants.SECTOR_CHUNKS, a.z + FrameConstants.SECTOR_CHUNKS);
        var nbt = terrain(a, "minecraft:stone", 100);
        NbtCompound chest = xyz("minecraft:chest", a.getStartX() + 3, 32, a.getStartZ() + 4);
        var home = new NbtCompound(); home.putString("dimension", SPACE.value()); home.putIntArray("pos", new int[]{a.getStartX() + 5, 35, a.getStartZ() + 6});
        var foreign = home.copy(); foreign.putString("dimension", "minecraft:the_nether");
        var brain = new NbtCompound(); var memories = new NbtCompound();
        var homeMemory = new NbtCompound(); homeMemory.put("value", home);
        var workMemory = new NbtCompound(); workMemory.put("value", foreign);
        memories.put("minecraft:home", homeMemory); memories.put("minecraft:job_site", workMemory);
        brain.put("memories", memories); chest.put("Brain", brain);
        nbt.getList("block_entities", NbtElement.COMPOUND_TYPE).add(chest);
        var tick = xyz("ignored", a.getStartX() + 3, 32, a.getStartZ() + 4);
        tick.remove("id"); tick.putString("i", "minecraft:stone"); tick.putInt("t", 7); tick.putInt("p", 0);
        tick.putLong(CanonicalTickMetadata.DEADLINE, Long.MAX_VALUE - 20); tick.putLong(CanonicalTickMetadata.ORDER, 9);
        nbt.getList("block_ticks", NbtElement.COMPOUND_TYPE).add(tick);
        nbt.putString(CanonicalTickMetadata.STORAGE_FRAME, before.toJson(dimension));
        FrameRegistry.forDimension(dimension, SPACE).commit(after);
        try (var store = open(dimension, "region")) {
            store.write(a, nbt); // The worker runs after the live frame moved; serialization captured its actual source.
            assertEquals(before.originYBlocks().add(ExactInteger.of(BOTTOM + HEIGHT)), store.skyCutoffs(before, a)[0]);
            var projected = store.prepareMerge(after, b, terrain(b, "minecraft:air", 100)).nbt();
            var restored = projected.getList("block_entities", NbtElement.COMPOUND_TYPE).getCompound(0);
            assertArrayEquals(new int[]{b.getStartX() + 3, -224, b.getStartZ() + 4}, ints(restored));
            var movedMemories = restored.getCompound("Brain").getCompound("memories");
            assertArrayEquals(new int[]{b.getStartX() + 5, -221, b.getStartZ() + 6}, movedMemories.getCompound("minecraft:home").getCompound("value").getIntArray("pos"));
            assertEquals(foreign, movedMemories.getCompound("minecraft:job_site").getCompound("value"), "foreign dimension anchors are not in this section chart");
            var restoredTick = projected.getList("block_ticks", NbtElement.COMPOUND_TYPE).getCompound(0);
            assertEquals(-224, restoredTick.getInt("y"));
            assertEquals(Long.MAX_VALUE - 20, restoredTick.getLong(CanonicalTickMetadata.DEADLINE));
            assertEquals(9, restoredTick.getLong(CanonicalTickMetadata.ORDER));
            assertEquals(7, restoredTick.getInt("t"), "private deadline restoration must not narrow a large native age to int");
            assertTrue(store.inspect(after, a).missingSections().size() > 0, "the delayed write must not be filed under the new origin");
            store.sync();
        }
        try (var store = open(dimension, "region")) {
            assertEquals("minecraft:stone", block(store.inspect(before, a).nbt(), 0));
        }
    }

    @Test void poiAndPassengerEntitiesShareSectionOwnersWithoutTreatingAbsentTerrainAsAir() throws Exception {
        Path dimension = fresh("records");
        var before = FrameState.zero(SPACE); var after = before.movedPages(1);
        var pos = new ChunkPos(2, -3);
        var poi = new NbtCompound(); var sections = new NbtCompound(); var row = new NbtCompound();
        row.putBoolean("Valid", true); var records = new NbtList(); var record = new NbtCompound();
        record.putString("type", "minecraft:home"); record.putInt("free_tickets", 1);
        record.putIntArray("pos", new int[]{35, 32, -44}); records.add(record); row.put("Records", records);
        sections.put("2", row); poi.put("Sections", sections);
        var entities = new NbtCompound(); var entityList = new NbtList();
        var vehicle = entity("minecraft:boat", 35.25, 32.5, -43.75);
        var riders = new NbtList(); riders.add(entity("minecraft:cow", 35.25, 33.5, -43.75)); vehicle.put("Passengers", riders);
        entityList.add(vehicle); entities.put("Entities", entityList);
        try (var pois = open(dimension, "poi"); var mobs = open(dimension, "entities")) {
            pois.write(pos, poi); mobs.write(pos, entities);
            var at = pois.inspect(after, pos).nbt().getCompound("Sections").getCompound("-14").getList("Records", NbtElement.COMPOUND_TYPE).getCompound(0);
            assertArrayEquals(new int[]{35, -224, -44}, at.getIntArray("pos"));
            var moved = mobs.inspect(after, pos).nbt().getList("Entities", NbtElement.COMPOUND_TYPE).getCompound(0);
            assertEquals(-223.5, moved.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
            assertEquals(-222.5, moved.getList("Passengers", NbtElement.COMPOUND_TYPE).getCompound(0).getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
            assertTrue(pois.inspect(after, pos).ready()); assertTrue(mobs.inspect(after, pos).ready());
            pois.sync(); mobs.sync();
        }
        try (var pois = open(dimension, "poi"); var mobs = open(dimension, "entities")) {
            assertEquals(poi.getCompound("Sections"), pois.inspect(before, pos).nbt().getCompound("Sections"));
            assertEquals(entityList, mobs.inspect(before, pos).nbt().getList("Entities", NbtElement.COMPOUND_TYPE));
        }
    }

    @Test void completedStructureStateRemainsSingleOwnedAndFreshCandidateStructuresAreRetained() throws Exception {
        Path dimension = fresh("structures"); var pos = new ChunkPos(2, -3);
        var before = FrameState.zero(SPACE); var after = before.movedPages(1);
        var saved = terrain(pos, "minecraft:stone", 100);
        starts(saved).put("minecraft:desert_pyramid", start(pos, -240, 80, true));
        references(saved).putLongArray("minecraft:desert_pyramid", new long[]{ChunkPos.toLong(3, -3)});
        var generated = terrain(pos, "minecraft:air", 100);
        starts(generated).put("minecraft:desert_pyramid", start(pos, 20, 40, false));
        starts(generated).put("minecraft:village", start(pos, 20, 40, false));
        try (var store = open(dimension, "region")) {
            store.write(pos, saved);
            var merged = store.prepareMerge(after, pos, generated).nbt();
            var old = starts(merged).getCompound("minecraft:desert_pyramid").getList("Children", NbtElement.COMPOUND_TYPE).getCompound(0);
            assertTrue(old.getBoolean("Chest"), "a generated start must not replace completed saved piece state");
            assertArrayEquals(new int[]{32, -496, -48, 47, -176, -33}, old.getIntArray("BB"), "intersecting pieces remain present even if their owner section is outside the window");
            assertTrue(starts(merged).contains("minecraft:village"), "new generation starts must not vanish before publication");
            assertArrayEquals(new long[]{ChunkPos.toLong(3, -3)}, references(merged).getLongArray("minecraft:desert_pyramid"));
            merged.putBoolean("isLightOn", true); completeLayoutAuthority(store, after, pos, merged); store.publishPrepared(after, pos, merged); store.sync();
            FrameRegistry.forDimension(dimension, SPACE).commit(after);
        }
        try (var store = open(dimension, "region")) {
            assertTrue(starts(store.read(pos)).getCompound("minecraft:desert_pyramid").getList("Children", NbtElement.COMPOUND_TYPE).getCompound(0).getBoolean("Chest"));
        }
    }

    @Test void mixedSimulationAndPendingTicksRequirePreparationAndMetadataRetainsEverySourceClock() throws Exception {
        Path dimension = fresh("clocks"); var pos = new ChunkPos(2, -3);
        var before = FrameState.zero(SPACE); var after = before.movedPages(1);
        var saved = terrain(pos, "minecraft:stone", 100); saved.putLong(SimulationCatchUp.TIME_TAG, 100); saved.putInt(SimulationCatchUp.SPEED_TAG, 3);
        var fresh = terrain(pos, "minecraft:air", 200); fresh.putLong(SimulationCatchUp.TIME_TAG, 200); fresh.putInt(SimulationCatchUp.SPEED_TAG, 3);
        pending(saved, pos, 32); pending(fresh, pos, 64);
        try (var store = open(dimension, "region")) {
            store.write(pos, saved);
            var merged = store.prepareMerge(after, pos, fresh);
            assertTrue(merged.needsPageCatchUp()); assertTrue(merged.needsPendingPreparation()); assertFalse(merged.ready());
            assertFalse(merged.nbt().contains(SimulationCatchUp.TIME_TAG), "one chunk-wide stamp cannot erase distinct page epochs");
            assertEquals(100, merged.pageMetadata().get(-14).getLong(SimulationCatchUp.TIME_TAG));
            assertEquals(200, merged.pageMetadata().get(4).getLong(SimulationCatchUp.TIME_TAG));
            assertEquals(2, merged.nbt().getList("block_ticks", NbtElement.COMPOUND_TYPE).size());
            fresh.remove(SimulationCatchUp.TIME_TAG); fresh.remove(SimulationCatchUp.SPEED_TAG);
            assertTrue(store.prepareMerge(after, pos, fresh).needsPageCatchUp(), "fresh unstamped pages cannot inherit an old page's elapsed simulation");
        }
    }

    @Test void incomingHaloCannotOverwriteSavedEditedBodyLighting() throws Exception {
        Path dimension = fresh("halo"); var pos = new ChunkPos(2, -3);
        var before = FrameState.zero(SPACE); var after = before.movedPages(1);
        var saved = terrain(pos, "minecraft:glowstone", 100);
        byte[] emitted = new byte[2048]; emitted[0] = 15;
        section(saved, -1).putByteArray("BlockLight", emitted);
        try (var store = open(dimension, "region")) {
            store.write(pos, saved);
            var incoming = terrain(pos, "minecraft:air", 100);
            completeLayoutAuthority(store, after, pos, incoming);
            store.publishPrepared(after, pos, incoming); // Its bottom halo denotes the saved real section -1.
            var oldView = store.inspect(before, pos);
            assertEquals("minecraft:glowstone", block(oldView.nbt(), -1));
            assertArrayEquals(emitted, section(oldView.nbt(), -1).getByteArray("BlockLight"));
            assertTrue(oldView.needsLighting(), "a conflicting halo never upgrades an uncertain boundary to lit");
            store.sync();
        }
        try (var store = open(dimension, "region")) {
            assertArrayEquals(emitted, section(store.inspect(before, pos).nbt(), -1).getByteArray("BlockLight"));
        }
    }

    @Test void nullEntityWriteUsesItsEnqueuedFrameAfterTheLiveFrameMoves() throws Exception {
        Path dimension = fresh("empty-source"); var pos = new ChunkPos(2, -3);
        var before = FrameState.zero(SPACE); var after = before.movedPages(1);
        var saved = new NbtCompound(); var values = new NbtList();
        values.add(entity("minecraft:cow", 35, 64, -44)); saved.put("Entities", values);
        FrameRegistry.forDimension(dimension, SPACE).commit(after);
        try (var store = open(dimension, "entities")) {
            store.writeCaptured(after, pos, saved);
            store.writeCaptured(before, pos, null); // An old worker reports empty only in the old logical range.
            assertEquals(values, store.inspect(after, pos).nbt().getList("Entities", NbtElement.COMPOUND_TYPE));
            assertTrue(store.inspect(before, pos).nbt().getList("Entities", NbtElement.COMPOUND_TYPE).isEmpty());
        }
    }

    @Test void optInNeverConvertsLegacyAndFullRequiresEveryRealSectionAndHalo() throws Exception {
        Path legacy = directory.resolve("legacy/dimensions/unbound/overworld");
        Files.createDirectories(legacy.resolve("unbound-pager/region")); Files.write(legacy.resolve("unbound-pager/region/r.0.0.ubr"), new byte[]{1});
        assertThrows(IOException.class, () -> UnboundStorage.enableCanonicalSections(legacy, BOTTOM, HEIGHT));
        Path untouched = directory.resolve("untouched/dimensions/unbound/overworld");
        try (var store = open(untouched, "region")) { assertFalse(UnboundStorage.canonicalSections(untouched)); assertTrue(store.root().toString().contains("unbound-pager")); }
        assertThrows(IOException.class, () -> UnboundStorage.enableCanonicalSections(untouched, BOTTOM, HEIGHT));
        Path fresh = fresh("strict"); var pos = new ChunkPos(2, -3);
        try (var store = open(fresh, "region")) {
            var missing = terrain(pos, "minecraft:stone", 100); missing.getList("sections", NbtElement.COMPOUND_TYPE).remove(1);
            assertThrows(IOException.class, () -> store.write(pos, missing)); assertNull(store.read(pos));
            var halo = terrain(pos, "minecraft:stone", 100); halo.getList("sections", NbtElement.COMPOUND_TYPE).remove(0);
            assertThrows(IOException.class, () -> store.write(pos, halo));
            var noBoundary = terrain(pos, "minecraft:stone", 100); noBoundary.remove(CanonicalSkyBoundary.TAG);
            assertThrows(IOException.class, () -> store.write(pos, noBoundary), "unknown excluded geometry cannot authorize a FULL body");
            assertThrows(IOException.class, () -> store.write(pos, null));
        }
    }

    @Test void completeBodiesWithAnUnknownExcludedLowerPaletteRequirePreparationAfterReopen() throws Exception {
        Path dimension = fresh("missing-lower-boundary"); var pos = new ChunkPos(2, -3); var frame = FrameState.zero(SPACE);
        try (var store = open(dimension, "region")) {
            var saved = terrain(pos, "minecraft:stone", 100);
            saved.getCompound(CanonicalSkyBoundary.TAG).remove(CanonicalSkyBoundary.LOWER_Y);
            saved.getCompound(CanonicalSkyBoundary.TAG).remove(CanonicalSkyBoundary.LOWER_BLOCKS);
            completeLayoutAuthority(store, frame, pos, saved); store.writeCaptured(frame, pos, saved); store.sync();
        }
        try (var store = open(dimension, "region")) {
            var read = store.inspect(frame, pos);
            assertTrue(read.missingSections().isEmpty(), "the body remains authoritative and complete");
            assertTrue(read.needsLighting(), "unknown lower geometry cannot become an AIR light boundary");
            assertFalse(read.nbt().getBoolean("isLightOn"));
            assertFalse(read.nbt().contains(CanonicalSkyBoundary.TAG), "admission must prepare the missing geometry before native light");
        }
    }

    @Test void excludedEditedBodyRetainsItsExactOwnerWhenTheVisibleWindowIsIncomplete() throws Exception {
        Path dimension = fresh("excluded-body"); var pos = new ChunkPos(2, -3);
        var source = FrameState.zero(SPACE); var target = source.movedPages(1);
        try (var store = open(dimension, "region")) {
            store.writeCaptured(source, pos, terrain(pos, "minecraft:glowstone", 100));
            assertFalse(store.inspect(target, pos).missingSections().isEmpty());
            var excluded = store.savedBodyGeometry(target, pos, -20).orElseThrow();
            assertEquals("minecraft:glowstone", excluded.getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name"));
            excluded.getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:air");
            assertEquals("minecraft:glowstone", store.savedBodyGeometry(target, pos, -20).orElseThrow().getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name"));
            assertTrue(store.savedBodyGeometry(source, pos, BOTTOM / 16 - 1).isEmpty(), "light halos cannot become owned body geometry");
        }
        try (var store = open(dimension, "region")) {
            assertEquals("minecraft:glowstone", store.savedBodyGeometry(target, pos, -20).orElseThrow().getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name"));
        }
    }

    @Test void columnRootLayoutIsVersionTwoAndExperimentalVersionOneIsNeverConverted() throws Exception {
        Path obsolete = directory.resolve("obsolete/dimensions/unbound/overworld");
        Files.createDirectories(obsolete);
        Files.writeString(obsolete.resolve(SectionStorageFormat.MARKER), "{\"format\":1,\"bottomY\":-256,\"height\":512}\n");
        assertThrows(IOException.class, () -> UnboundStorage.forDirectory(obsolete.resolve("region"), false));
        assertThrows(IOException.class, () -> UnboundStorage.enableCanonicalSections(obsolete, BOTTOM, HEIGHT));
        assertEquals("{\"format\":1,\"bottomY\":-256,\"height\":512}\n", Files.readString(obsolete.resolve(SectionStorageFormat.MARKER)));
        Path dimension = fresh("column-layout");
        assertTrue(Files.readString(dimension.resolve(SectionStorageFormat.MARKER)).contains("\"format\":2"));
        try (var store = open(dimension, "region")) { assertTrue(store.root().toString().contains("unbound-sections-v2")); }
    }

    @Test void interruptedBodyAndCatalogRewriteReopensThePreviousCompleteColumnRoot() throws Exception {
        Path dimension = fresh("atomic-column"); var pos = new ChunkPos(2, -3);
        var saved = terrain(pos, "minecraft:stone", 100);
        starts(saved).put("minecraft:desert_pyramid", start(pos, 20, 40, true));
        try (var storage = open(dimension, "region")) { storage.write(pos, saved); storage.sync(); }
        var interrupted = open(dimension, "region");
        var incoming = terrain(pos, "minecraft:diamond_block", 200);
        starts(incoming).put("minecraft:desert_pyramid", start(pos, 20, 40, false));
        interrupted.write(pos, incoming);
        // A crash can durably retain all new immutable records without publishing their selecting root.
        var sectionsField = UnboundStorage.class.getDeclaredField("sections"); sectionsField.setAccessible(true);
        var owner = sectionsField.get(interrupted);
        var storeField = owner.getClass().getDeclaredField("store"); storeField.setAccessible(true);
        ((dev.kyoki.unbound.pager.SectionStore)storeField.get(owner)).close();
        try (var recovered = open(dimension, "region")) {
            var root = recovered.inspect(FrameState.zero(SPACE), pos).nbt();
            assertEquals("minecraft:stone", block(root, 0));
            assertEquals(100, root.getLong("LastUpdate"));
            assertTrue(starts(root).getCompound("minecraft:desert_pyramid").getList("Children", NbtElement.COMPOUND_TYPE).getCompound(0).getBoolean("Chest"), "catalog and authoritative body select the same old complete root");
            recovered.write(pos, incoming); recovered.sync();
        }
        try (var recovered = open(dimension, "region")) {
            var root = recovered.inspect(FrameState.zero(SPACE), pos).nbt();
            assertEquals("minecraft:diamond_block", block(root, 0));
            assertEquals(200, root.getLong("LastUpdate"));
            assertFalse(starts(root).getCompound("minecraft:desert_pyramid").getList("Children", NbtElement.COMPOUND_TYPE).getCompound(0).getBoolean("Chest"));
        }
    }

    @Test void canonicalBodyAndRoofSharePublicationAndClockOnlyResavesKeepLightRevisionsStable() throws Exception {
        Path dimension = fresh("roof-revisions"); var pos = new ChunkPos(2, -3); var frame = FrameState.zero(SPACE);
        try (var storage = open(dimension, "region")) {
            storage.write(pos, terrain(pos, "minecraft:stone", 100));
            var first = storage.columnRevisions(frame, pos);
            assertEquals(ExactInteger.of(256), storage.skyCutoffs(frame, pos)[0]);
            storage.write(pos, terrain(pos, "minecraft:stone", 200));
            var clock = storage.columnRevisions(frame, pos);
            assertNotEquals(first.body(), clock.body());
            assertEquals(first.sky(), clock.sky()); assertEquals(first.geometry(), clock.geometry());
            var edit = terrain(pos, "minecraft:stone", 200);
            section(edit, 15).getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:air");
            storage.write(pos, edit);
            var roof = storage.columnRevisions(frame, pos);
            assertNotEquals(clock.sky(), roof.sky()); assertNotEquals(clock.geometry(), roof.geometry());
            assertEquals(ExactInteger.of(240), storage.skyCutoffs(frame, pos)[0], "deleting the highest roof reveals the next owned section");
            assertEquals("minecraft:air", block(storage.inspect(frame, pos).nbt(), 15));
            assertTrue(storage.inspect(frame, pos).needsLighting(), "a geometry rewrite cannot reuse old native light authority");
            storage.sync();
        }
        try (var storage = open(dimension, "region")) {
            assertEquals(ExactInteger.of(240), storage.skyCutoffs(frame, pos)[0]);
            assertEquals("minecraft:air", block(storage.inspect(frame, pos).nbt(), 15));
        }
    }

    @Test void savedDistantRoofOrExcludedNeighborPreventsPristineFreshAdmission() throws Exception {
        Path dimension = fresh("remote-authority"); var pos = new ChunkPos(2, -3); var frame = FrameState.zero(SPACE);
        var distant = frame.movedPages(ExactInteger.TEN.pow(30));
        try (var storage = open(dimension, "region")) {
            storage.writeCaptured(distant, pos, terrain(pos, "minecraft:stone", 100));
            var own = storage.inspect(frame, pos);
            assertTrue(own.anyStored(), "a roof outside the visible native window remains authoritative");
            assertNull(own.nbt()); assertEquals(HEIGHT / 16, own.missingSections().size());
            var neighbor = storage.inspect(frame, new ChunkPos(pos.x + 1, pos.z));
            assertTrue(neighbor.anyStored(), "nearby persisted boundary authority must enter private preparation");
            assertNull(neighbor.nbt());
            assertFalse(storage.inspect(frame, new ChunkPos(100, 100)).anyStored());
        }
    }

    @Test void absentColumnLookupDoesNotScaleWithNativeHeightAndKeepsExactProtoScratch() throws Exception {
        var config = new dev.kyoki.unbound.pager.PagerConfig(1 << 20, 4, dev.kyoki.unbound.pager.PagerConfig.Durability.BATCH, 1);
        var counted = new CountedCold(new dev.kyoki.unbound.pager.RegionColdStore(directory.resolve("counted"), config));
        var coordinates = new dev.kyoki.unbound.gameplay.PagedValueStore(directory.resolve("counted-coordinates"));
        try (var store = new dev.kyoki.unbound.pager.SectionStore(new dev.kyoki.unbound.pager.Pager(counted, config), coordinates)) {
            var small = new CanonicalWindowStorage(store, coordinates, new SectionStorageFormat.Window(-256, 512), dev.kyoki.unbound.frame.StorageTranslation.Kind.REGION);
            var large = new CanonicalWindowStorage(store, coordinates, new SectionStorageFormat.Window(-768, 1536), dev.kyoki.unbound.frame.StorageTranslation.Kind.REGION);
            var frame = FrameState.zero(SPACE); var pos = new ChunkPos(2, -3);
            int before = counted.reads;
            var first = small.inspect(frame, pos); int smallReads = counted.reads - before;
            before = counted.reads;
            var second = large.inspect(frame, pos); int largeReads = counted.reads - before;
            assertEquals(smallReads, largeReads, "authoritative root absence must avoid one body/halo lookup for every native section");
            assertFalse(first.anyStored()); assertFalse(second.anyStored());
            assertEquals(32, first.missingSections().size()); assertEquals(96, second.missingSections().size());
            var scratch = new NbtCompound(); scratch.putString("Status", "minecraft:noise");
            small.write(frame, pos, scratch);
            assertEquals("minecraft:noise", small.inspect(frame, pos).nbt().getString("Status"));
            assertEquals("minecraft:noise", large.inspect(frame, pos).nbt().getString("Status"), "scratch remains keyed by its exact frame rather than the number of body slots");
        }
    }

    private static final class CountedCold implements dev.kyoki.unbound.pager.ColdBacking {
        final dev.kyoki.unbound.pager.ColdBacking delegate; int reads;
        CountedCold(dev.kyoki.unbound.pager.ColdBacking delegate) { this.delegate = delegate; }
        @Override public java.util.Optional<dev.kyoki.unbound.pager.StoredChunk> read(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws IOException { reads++; return delegate.read(key); }
        @Override public boolean contains(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws IOException { return delegate.contains(key); }
        @Override public void write(dev.kyoki.unbound.spatial.LogicalChunkKey key, byte[] value, int version) throws IOException { delegate.write(key, value, version); }
        @Override public void delete(dev.kyoki.unbound.spatial.LogicalChunkKey key) throws IOException { delegate.delete(key); }
        @Override public void sync() throws IOException { delegate.sync(); }
        @Override public void close() throws IOException { delegate.close(); }
    }

    private static NbtCompound nativeStoneHeightmaps() {
        var biomes = new net.minecraft.registry.SimpleRegistry<net.minecraft.world.biome.Biome>(net.minecraft.registry.RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        net.minecraft.registry.Registry.register(biomes, net.minecraft.world.biome.BiomeKeys.PLAINS,
                net.minecraft.registry.BuiltinRegistries.createWrapperLookup().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME).getOrThrow(net.minecraft.world.biome.BiomeKeys.PLAINS).value());
        var chunk = new net.minecraft.world.chunk.ProtoChunk(new ChunkPos(2, -3), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                net.minecraft.world.HeightLimitView.create(BOTTOM, HEIGHT), biomes, null);
        for (int i = 0; i < chunk.countVerticalSections(); i++) chunk.getSectionArray()[i] = new net.minecraft.world.chunk.ChunkSection(
                new net.minecraft.world.chunk.PalettedContainer<>(net.minecraft.block.Block.STATE_IDS, net.minecraft.block.Blocks.STONE.getDefaultState(), net.minecraft.world.chunk.PalettedContainer.PaletteProvider.BLOCK_STATE),
                new net.minecraft.world.chunk.PalettedContainer<>(biomes.getIndexedEntries(), biomes.entryOf(net.minecraft.world.biome.BiomeKeys.PLAINS), net.minecraft.world.chunk.PalettedContainer.PaletteProvider.BIOME));
        net.minecraft.world.Heightmap.populateHeightmaps(chunk, net.minecraft.world.chunk.ChunkStatus.FULL.getHeightmapTypes());
        var result = new NbtCompound();
        for (var entry : chunk.getHeightmaps()) result.putLongArray(entry.getKey().getName(), entry.getValue().asLongArray().clone());
        return result;
    }

    private Path fresh(String name) throws Exception {
        Path dimension = directory.resolve(name + "/dimensions/unbound/overworld");
        UnboundStorage.enableCanonicalSections(dimension, BOTTOM, HEIGHT); return dimension;
    }
    private static UnboundStorage open(Path dimension, String kind) throws Exception { return UnboundStorage.forDirectory(dimension.resolve(kind), false).orElseThrow(); }
    /** Layout fixture only: native solver correctness is checked by independent lighting/native tests. */
    static void completeLayoutAuthority(UnboundStorage store, FrameState frame, ChunkPos pos, NbtCompound root) throws Exception {
        int[] floors = new int[256]; java.util.Arrays.fill(floors, Integer.MIN_VALUE);
        var proof = CanonicalSkyLight.create(new dev.kyoki.unbound.gameplay.PagedValueStore(store.root().resolve("coordinates")),
                frame, pos, BOTTOM / 16, (BOTTOM + HEIGHT) / 16, floors, new byte[2048], store.captureSkyWitnesses(frame, pos));
        root.put(CanonicalSkyLight.TAG, proof.nbt()); root.putBoolean("isLightOn", true);
    }
    private static NbtCompound uniformBaseline(NbtCompound root, int nativeSummaryOffset) {
        var baseline = new NbtCompound(); var sections = new NbtList();
        for (NbtElement value : root.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)value; if (!section.contains("block_states", NbtElement.COMPOUND_TYPE)) continue;
            var entry = new NbtCompound(); entry.putInt("Y", section.getByte("Y")); entry.put("block_states", section.getCompound("block_states").copy());
            byte[] summary = new byte[256]; java.util.Arrays.fill(summary, (byte)nativeSummaryOffset); entry.putByteArray("sky_summary", summary); sections.add(entry);
        }
        baseline.put("sections", sections); return baseline;
    }
    static NbtCompound terrain(ChunkPos pos, String block, long time) {
        var root = new NbtCompound(); root.putInt("DataVersion", SharedConstants.getGameVersion().getSaveVersion().getId());
        root.putInt("xPos", pos.x); root.putInt("zPos", pos.z); root.putInt("yPos", BOTTOM / 16);
        root.putString("Status", "minecraft:full"); root.putBoolean("isLightOn", true); root.putLong("LastUpdate", time); root.putLong("InhabitedTime", 7);
        var sections = new NbtList(); var post = new NbtList();
        for (int y = BOTTOM / 16 - 1; y <= (BOTTOM + HEIGHT) / 16; y++) {
            var section = new NbtCompound(); section.putByte("Y", (byte)y); section.putByteArray("BlockLight", new byte[2048]); section.putByteArray("SkyLight", new byte[2048]);
            if (y >= BOTTOM / 16 && y < (BOTTOM + HEIGHT) / 16) {
                var states = new NbtCompound(); var palette = new NbtList(); var entry = new NbtCompound(); entry.putString("Name", block); palette.add(entry); states.put("palette", palette);
                var biomes = new NbtCompound(); var biome = new NbtList(); biome.add(NbtString.of("minecraft:plains")); biomes.put("palette", biome);
                section.put("block_states", states); section.put("biomes", biomes); post.add(new NbtList());
            }
            sections.add(section);
        }
        root.put("sections", sections); root.put("PostProcessing", post);
        var above = new NbtCompound(); var airPalette = new NbtList(); var air = new NbtCompound();
        air.putString("Name", "minecraft:air"); airPalette.add(air); above.put("palette", airPalette);
        root.put(CanonicalSkyBoundary.TAG, CanonicalSkyBoundary.encode((BOTTOM + HEIGHT) / 16, above, BOTTOM / 16 - 1, above));
        for (String key : new String[]{"block_entities", "entities", "block_ticks", "fluid_ticks"}) root.put(key, new NbtList());
        var structures = new NbtCompound(); structures.put("starts", new NbtCompound()); structures.put("References", new NbtCompound()); root.put("structures", structures);
        return root;
    }
    private static NbtCompound section(NbtCompound nbt, int y) { return nbt.getList("sections", NbtElement.COMPOUND_TYPE).stream().map(value -> (NbtCompound)value).filter(value -> value.getByte("Y") == y).findFirst().orElseThrow(); }
    private static String block(NbtCompound nbt, int y) { return section(nbt, y).getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).getString("Name"); }
    private static NbtCompound xyz(String id, int x, int y, int z) { var nbt = new NbtCompound(); nbt.putString("id", id); nbt.putInt("x", x); nbt.putInt("y", y); nbt.putInt("z", z); return nbt; }
    private static int[] ints(NbtCompound nbt) { return new int[]{nbt.getInt("x"), nbt.getInt("y"), nbt.getInt("z")}; }
    private static NbtCompound entity(String id, double x, double y, double z) { var nbt = new NbtCompound(); nbt.putString("id", id); var pos = new NbtList(); pos.add(NbtDouble.of(x)); pos.add(NbtDouble.of(y)); pos.add(NbtDouble.of(z)); nbt.put("Pos", pos); return nbt; }
    private static NbtCompound starts(NbtCompound nbt) { return nbt.getCompound("structures").getCompound("starts"); }
    private static NbtCompound references(NbtCompound nbt) { return nbt.getCompound("structures").getCompound("References"); }
    private static NbtCompound start(ChunkPos pos, int min, int max, boolean chest) { var start = new NbtCompound(); start.putString("id", "minecraft:desert_pyramid"); start.putInt("ChunkX", pos.x); start.putInt("ChunkZ", pos.z); var pieces = new NbtList(); var piece = new NbtCompound(); piece.putString("id", "minecraft:TeDP"); piece.putIntArray("BB", new int[]{pos.getStartX(), min, pos.getStartZ(), pos.getEndX(), max, pos.getEndZ()}); piece.putBoolean("Chest", chest); pieces.add(piece); start.put("Children", pieces); return start; }
    private static void pending(NbtCompound root, ChunkPos pos, int y) { var tick = xyz("ignored", pos.getStartX() + 3, y, pos.getStartZ() + 4); tick.remove("id"); tick.putString("i", "minecraft:stone"); tick.putInt("p", 0); tick.putInt("t", 7); tick.putLong(CanonicalTickMetadata.PENDING, -1); root.getList("block_ticks", NbtElement.COMPOUND_TYPE).add(tick); }
}
