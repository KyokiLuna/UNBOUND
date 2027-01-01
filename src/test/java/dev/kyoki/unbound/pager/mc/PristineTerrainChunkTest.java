package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.spatial.SpaceId;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.BuiltinRegistries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.BelowZeroRetrogen;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.chunk.BlendingData;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PristineTerrainChunkTest {
    private static final FrameState FRAME = FrameState.zero(new SpaceId("unbound:terrain_test"));
    @TempDir Path scratch;
    @BeforeAll static void bootstrap() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }

    @Test void unknownMutableTagsAndDeepOrOversizedTreesRequirePersistence() {
        var source = snapshot();
        var cache = new PristineTerrainChunk.Baselines(3, 100000);
        source.putByteArray("data", new byte[]{2, 3});
        var token = cache.capture(FRAME, source, true);
        assertNotNull(token);
        source.put("data", new net.minecraft.nbt.NbtByteArray(new byte[]{2, 3}) {
            @Override public net.minecraft.nbt.NbtElement copy() { return this; }
        });
        assertFalse(cache.matches(token, FRAME, source, true));
        assertNull(cache.capture(FRAME, source, true));
        source.putByteArray("data", new byte[100000]);
        assertNull(cache.capture(FRAME, source, true));
        source.remove("data");
        var parent = source;
        for (int i = 0; i <= net.minecraft.nbt.NbtElement.MAX_DEPTH; i++) {
            var nested = new NbtCompound();
            parent.put("child", nested);
            parent = nested;
        }
        assertNull(cache.capture(FRAME, source, true));
    }

    @Test void nestedCompoundsAndAllVanillaScalarsRespectNativeEqualityAndAccounting() {
        var source = snapshot();
        var nested = new NbtCompound();
        nested.putString("Aa", "first");
        nested.putString("BB", "second");
        nested.putLong("", 0);
        nested.putByte("byte", (byte)1);
        nested.putShort("short", (short)2);
        nested.putInt("int", 3);
        nested.putFloat("float", 1.25f);
        nested.putDouble("double", -3.125);
        nested.put("emptyCompound", new NbtCompound());
        nested.put("emptyList", new NbtList());
        source.put("nested", nested);
        source.remove("LastUpdate");
        var proof = PristineSnapshot.capture(source, source.getSizeInBytes());
        assertNotNull(proof);
        assertEquals(source.getSizeInBytes(), proof.bytes);
        nested.remove("Aa");
        nested.putString("Aa", "first");
        assertTrue(proof.matches(source));
        for (var key : nested.getKeys()) {
            var copy = source.copy();
            copy.getCompound("nested").remove(key);
            assertFalse(proof.matches(copy));
        }
        nested.putDouble("float", 1.25);
        assertFalse(proof.matches(source), "the same number encoded as a different tag type is an edit");
    }
    @Test void aConsumedReceiptCannotEvictItsReplacement() throws Exception {
        var live = FrameRegistry.forDimension(scratch, FRAME.space());
        var frame = live.state();
        PristineVoidChunk.registerGenerator(live, UnboundStorage.WORLDGEN_VERSION, -64, 320);
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        var key = frame.chunkKey(2, 3);
        var nbt = snapshot();
        var proof = new PristineTerrainChunk.Candidate(new WeakReference<>(live), frame, key, cache,
                cache.capture(frame, nbt, true));
        PristineTerrainChunk.approve(proof, nbt);
        assertFalse(PristineTerrainChunk.canElide(live, frame, key, nbt.copy()));
        assertTrue(PristineTerrainChunk.canElide(live, frame, key, nbt));
        assertFalse(PristineTerrainChunk.canElide(live, frame, key, nbt));
        PristineTerrainChunk.approve(proof, nbt);
        var pending = new java.util.ArrayList<NbtCompound>();
        for (int i = 0; i < 127; i++) {
            var other = snapshot();
            pending.add(other);
            PristineTerrainChunk.approve(proof, other);
        }
        assertTrue(PristineTerrainChunk.canElide(live, frame, key, nbt));
        for (var other : pending) assertTrue(PristineTerrainChunk.canElide(live, frame, key, other));

        PristineTerrainChunk.approve(proof, nbt);
        for (var other : pending) PristineTerrainChunk.approve(proof, other);
        var last = snapshot();
        PristineTerrainChunk.approve(proof, last);
        assertFalse(PristineTerrainChunk.canElide(live, frame, key, nbt));
        for (var other : pending) assertTrue(PristineTerrainChunk.canElide(live, frame, key, other));
        PristineTerrainChunk.reset();
        assertFalse(PristineTerrainChunk.canElide(live, frame, key, last));
    }

    @Test void captureOwnsNestedValuesAndChecksBothShapesAndTypes() {
        var baseline = column();
        var cache = new PristineTerrainChunk.Baselines(64, 16L << 20);
        var altered = baseline.copy();
        var token = cache.capture(FRAME, altered, true);
        altered.getLongArray("height")[0]++;
        section(altered).getByteArray("SkyLight")[0] = 1;
        section(altered).getCompound("block_states").getList("palette", 10).clear();
        assertTrue(cache.matches(token, FRAME, baseline, true));
        assertFalse(cache.matches(token, FRAME, altered, true));
        var mutations = List.<java.util.function.Consumer<NbtCompound>>of(
                n -> n.getLongArray("height")[0]++,
                n -> section(n).getIntArray("test")[0]++,
                n -> section(n).getByteArray("SkyLight")[1000]++,
                n -> section(n).putLong("LastUpdate", 2),
                n -> section(n).putString("unbound_wchunk", "changed"),
                n -> section(n).putInt("Y", 0),
                n -> section(n).put("block_states", new NbtList()),
                n -> section(n).getCompound("block_states").getList("palette", 10).getCompound(0).putString("Name", "other"),
                n -> n.put("sections", new NbtCompound()),
                n -> n.getList("sections", 10).remove(0),
                n -> java.util.Collections.swap(n.getList("sections", 10), 0, 1),
                n -> n.putString("extra", "same amount of data"),
                n -> { n.remove("Aa"); n.putString("BB", "same hash"); });
        for (var mutation : mutations) {
            var changed = baseline.copy();
            mutation.accept(changed);
            var fresh = cache.capture(FRAME, baseline, true);
            assertNotNull(fresh);
            assertFalse(cache.matches(fresh, FRAME, changed, true));
            assertFalse(cache.matches(fresh, FRAME, baseline, true));
        }
    }

    @Test void exactByteBudgetAndKeyOrderAgreeWithCanonicalVanillaCopy() {
        var source = column();
        var canonical = source.copy();
        canonical.remove("LastUpdate");
        int size = canonical.getSizeInBytes();
        source.putIntArray("unbound_wchunk", new int[]{2, 3});
        var cache = new PristineTerrainChunk.Baselines(3, 2L * size);
        var a = cache.capture(FRAME, source, true);
        var b = cache.capture(FRAME, source, true);
        var reordered = new NbtCompound();
        var keys = new java.util.ArrayList<>(canonical.getKeys());
        java.util.Collections.reverse(keys);
        for (var key : keys) reordered.put(key, canonical.get(key));
        assertTrue(cache.matches(a, FRAME, reordered, true));
        var c = cache.capture(FRAME, source, true);
        assertFalse(cache.matches(b, FRAME, source, true));
        assertTrue(cache.matches(a, FRAME, source, true));
        assertTrue(cache.matches(c, FRAME, source, true));
        assertNull(new PristineTerrainChunk.Baselines(1, size - 1).capture(FRAME, source, true));
        assertNotNull(new PristineTerrainChunk.Baselines(1, size).capture(FRAME, source, true));
    }

    @Test void snapshotAndTwoChecksAvoidRepeatedFullColumnCopies() {
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long thread = Thread.currentThread().getId();
        var cache = new PristineTerrainChunk.Baselines(128, 16L << 20);
        var column = column();
        var save = column.copy();
        save.putLong("LastUpdate", 500);
        for (int i = 0; i < 64; i++) {
            var t = cache.capture(FRAME, column, true);
            assertTrue(cache.matches(t, FRAME, save, true));
        }
        int count = 128;
        long before = bean.getThreadAllocatedBytes(thread);
        var tokens = new PristineTerrainChunk.Token[count];
        for (int i = 0; i < count; i++) tokens[i] = cache.capture(FRAME, column, true);
        long captured = bean.getThreadAllocatedBytes(thread);
        int matched = 0;
        for (var token : tokens) for (int pass = 0; pass < 2; pass++)
            if (cache.matches(token, FRAME, save, true)) matched++;
        long checked = bean.getThreadAllocatedBytes(thread);
        long capture = (captured - before) / count;
        long checks = (checked - captured) / count;
        System.out.println("Pristine bytes per column capture=" + capture + " two checks=" + checks);
        assertEquals(2 * count, matched);
        assertTrue(capture < 24 * 1024, "capture still rebuilds the NBT tree");
        assertTrue(checks < 1024, "matching should read both inputs without copying");
    }

    private static NbtCompound section(NbtCompound root) {
        return root.getList("sections", 10).getCompound(0);
    }

    private static NbtCompound column() {
        var root = snapshot();
        root.putString("Aa", "same hash");
        root.putLongArray("height", new long[37]);
        var sections = new NbtList();
        for (int y = 0; y < 26; y++) {
            var section = new NbtCompound();
            section.putByte("Y", (byte)y);
            section.putIntArray("test", new int[]{y, 2});
            section.putLong("LastUpdate", 1);
            section.putString("unbound_wchunk", "nested");
            var states = new NbtCompound();
            var palette = new NbtList();
            var air = new NbtCompound();
            air.putString("Name", "minecraft:air");
            palette.add(air);
            states.put("palette", palette);
            section.put("block_states", states);
            var biomes = new NbtCompound();
            var ids = new NbtList();
            ids.add(net.minecraft.nbt.NbtString.of("minecraft:the_end"));
            biomes.put("palette", ids);
            section.put("biomes", biomes);
            assertTrue(dev.kyoki.unbound.worldgen.GenerationLightSerialization.writeUniform(section, "SkyLight",
                    new net.minecraft.world.chunk.ChunkNibbleArray(15)));
            sections.add(section);
        }
        root.put("sections", sections);
        return root;
    }

    @Test void anObservedFirstSaveNeverCreatesItsOwnBaseline() {
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        assertFalse(cache.matches(null, FRAME, snapshot(), true));
        var baseline = cache.capture(FRAME, snapshot(), true);
        assertTrue(cache.matches(baseline, FRAME, snapshot(), true));
        var edited = snapshot(); edited.putString("blocks", "player diamond");
        assertFalse(cache.matches(baseline, FRAME, edited, true));
        assertFalse(cache.matches(baseline, FRAME, snapshot(), true), "a changed chunk stays uncertain, even if later reverted");
    }

    @Test void metadataPolicyIgnoresOnlySerializationTimeAndTheStorageStamp() {
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        var baseline = cache.capture(FRAME, snapshot(), true);
        var later = snapshot(); later.putLong("LastUpdate", 999); later.putIntArray("unbound_wchunk", new int[]{2, 3});
        assertTrue(cache.matches(baseline, FRAME, later, true));
        later.putLong("InhabitedTime", 1);
        assertFalse(cache.matches(baseline, FRAME, later, true));
    }

    @Test void generatedOrSeparatelyStoredEntitiesAndUnknownFramesPersist() {
        var cache = new PristineTerrainChunk.Baselines(2, 100000);
        assertNull(cache.capture(FRAME, snapshot(), false), "generated entities would respawn when terrain regenerates");
        var baseline = cache.capture(FRAME, snapshot(), true);
        assertFalse(cache.matches(baseline, FRAME, snapshot(), false), "hidden or pending entity storage is not empty proof");
        assertFalse(cache.matches(baseline, FRAME.moved(BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO), snapshot(), true));
    }

    @Test void postprocessingCannotRefreshEvenAnUnchangedPreAccessBaseline() {
        var cache = new PristineTerrainChunk.Baselines(3, 100000);
        var baseline = cache.capture(FRAME, snapshot(), true);
        assertTrue(cache.matches(baseline, FRAME, snapshot(), true));
        var processed = snapshot(); processed.putString("post", "drained");
        assertFalse(cache.matches(baseline, FRAME, processed, true), "ordinary terrain never incorporates neighbor-dependent postprocessing into its baseline");
        assertFalse(cache.matches(baseline, FRAME, snapshot(), true), "a postprocessing change permanently invalidates the old baseline");
        assertFalse(cache.matches(baseline, FRAME, processed, true));

        var unsafe = cache.capture(FRAME, snapshot(), true);
        var edited = snapshot(); edited.putString("blocks", "edited before postprocessing");
        assertFalse(cache.matches(unsafe, FRAME, edited, true));
        assertFalse(cache.matches(unsafe, FRAME, snapshot(), true));
        assertFalse(cache.matches(unsafe, FRAME, edited, true));
    }

    @Test void evictionAndOversizedSnapshotsPersistRatherThanRegenerate() {
        var cache = new PristineTerrainChunk.Baselines(1, 100000);
        var old = cache.capture(FRAME, snapshot(), true);
        var latest = cache.capture(FRAME, snapshot(), true);
        assertFalse(cache.matches(old, FRAME, snapshot(), true));
        assertTrue(cache.matches(latest, FRAME, snapshot(), true));
        assertNull(new PristineTerrainChunk.Baselines(2, 1).capture(FRAME, snapshot(), true));
    }

    @Test void realStorageRequiresTheExactApprovedSerializationAndRejectsTampering() throws Exception {
        Path directory = scratch.resolve("dimensions/unbound/terrain_test/region");
        try (var storage = UnboundStorage.forDirectory(directory, true).orElseThrow()) {
            var live = FrameRegistry.existing(directory.getParent());
            FrameState frame = live.state();
            PristineVoidChunk.registerGenerator(live, UnboundStorage.WORLDGEN_VERSION, -64, 320);
            var cache = new PristineTerrainChunk.Baselines(2, 100000);
            var token = cache.capture(frame, snapshot(), true);
            var candidate = new PristineTerrainChunk.Candidate(new WeakReference<>(live), frame, frame.chunkKey(2, 3), cache, token);
            var pristine = snapshot();
            storage.write(new ChunkPos(2, 3), pristine); storage.sync();
            assertNotNull(storage.read(new ChunkPos(2, 3)), "first save alone is not proof");
            PristineTerrainChunk.approve(candidate, pristine);
            storage.write(new ChunkPos(2, 3), pristine); storage.sync();
            assertNull(storage.read(new ChunkPos(2, 3)));
            try (var files = Files.walk(storage.root())) { assertEquals(0, files.filter(p -> p.toString().endsWith(".ubr")).count()); }
            storage.write(new ChunkPos(2, 3), pristine.copy()); storage.sync();
            assertNotNull(storage.read(new ChunkPos(2, 3)), "a different serialization must get its own proof");
            var edited = snapshot(); PristineTerrainChunk.approve(candidate, edited); edited.putString("blocks", "late edit");
            storage.write(new ChunkPos(2, 3), edited); storage.sync();
            assertEquals("late edit", storage.read(new ChunkPos(2, 3)).getString("blocks"));
        }
    }

    @Test void freshTerrainWithAnyDeferredPostprocessingTicksOrEntitiesPersists() {
        var source = source(UpgradeData.NO_UPGRADE_DATA);
        var pos = source.getPos().getBlockPos(2, 70, 3);
        source.setBlockState(pos, Blocks.STONE.getDefaultState(), false);
        assertTrue(PristineTerrainChunk.safeFreshSource(source, FRAME), "ordinary generated stone can qualify");
        source.markBlockForPostProcessing(pos);
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
        source = source(UpgradeData.NO_UPGRADE_DATA);
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, pos, 1, 0));
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
        source = source(UpgradeData.NO_UPGRADE_DATA);
        source.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.WATER, pos, 1, 0));
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
        source = source(UpgradeData.NO_UPGRADE_DATA);
        source.addEntity(new NbtCompound());
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
        source = source(UpgradeData.NO_UPGRADE_DATA);
        source.setBlockEntity(new ChestBlockEntity(pos, Blocks.CHEST.getDefaultState()));
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
        source = source(UpgradeData.NO_UPGRADE_DATA);
        var pending = new NbtCompound(); pending.putInt("x", pos.getX()); pending.putInt("y", pos.getY()); pending.putInt("z", pos.getZ());
        source.addPendingBlockEntityNbt(pending);
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
    }

    @Test void shiftedBlendedAndRetrogenTerrainCannotAcquireOrdinaryBaselines() {
        var source = source(UpgradeData.NO_UPGRADE_DATA);
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME.moved(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ONE)));
        assertTrue(PristineTerrainChunk.safeFreshSource(source, FRAME.moved(BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)),
                "horizontal translated charts use the same proven generation path");
        var blend = new NbtCompound(); blend.putInt("min_section", 0); blend.putInt("max_section", 16);
        source.setBlendingData(BlendingData.CODEC.parse(NbtOps.INSTANCE, blend).result().orElseThrow());
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
        source = source(UpgradeData.NO_UPGRADE_DATA);
        var retro = new NbtCompound(); retro.putString("target_status", "minecraft:full");
        source.setBelowZeroRetrogen(BelowZeroRetrogen.fromNbt(retro));
        assertNotNull(source.getBelowZeroRetrogen());
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME));
    }

    @Test void aLocateReferenceAddedBeforeFullCannotBecomeARegenerableBaseline() {
        var source = source(UpgradeData.NO_UPGRADE_DATA);
        var structure = BuiltinRegistries.createWrapperLookup().getWrapperOrThrow(RegistryKeys.STRUCTURE)
                .getOrThrow(net.minecraft.world.gen.structure.StructureKeys.DESERT_PYRAMID).value();
        var piece = new net.minecraft.structure.DesertTempleGenerator(net.minecraft.util.math.random.Random.create(1), 32, 48);
        var start = new net.minecraft.structure.StructureStart(structure, source.getPos(), 0,
                new net.minecraft.structure.StructurePiecesList(List.of(piece)));
        source.setStructureStart(structure, start);
        assertTrue(PristineTerrainChunk.safeFreshSource(source, FRAME));
        start.incrementReferences();
        assertFalse(PristineTerrainChunk.safeFreshSource(source, FRAME),
                "regeneration would reset a locate reference recorded before the fresh FULL constructor");
    }

    @Test void completedUpgradeIndicesDoNotProveTheNeighborTickListsEmpty() {
        for (String key : List.of("neighbor_block_ticks", "neighbor_fluid_ticks")) {
            var nbt = new NbtCompound(); var ticks = new NbtList(); var tick = new NbtCompound();
            tick.putString("i", key.equals("neighbor_block_ticks") ? "minecraft:stone" : "minecraft:water");
            tick.putInt("x", 2); tick.putInt("y", 70); tick.putInt("z", 3); ticks.add(tick); nbt.put(key, ticks);
            var upgrade = new UpgradeData(nbt, HeightLimitView.create(-64, 384));
            assertTrue(upgrade.isDone(), "vanilla isDone ignores the neighbor tick queues");
            assertFalse(PristineTerrainChunk.safeFreshSource(source(upgrade), FRAME), key);
        }
        var sides = new NbtCompound(); sides.putByte("Sides", (byte)1);
        assertFalse(PristineTerrainChunk.safeFreshSource(source(new UpgradeData(sides, HeightLimitView.create(-64, 384))), FRAME));
        assertTrue(PristineTerrainChunk.safeFreshSource(source(new UpgradeData(new NbtCompound(), HeightLimitView.create(-64, 384))), FRAME));
    }

    private static Registry<Biome> biomes;
    private static ProtoChunk source(UpgradeData upgrade) {
        if (biomes == null) {
            biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
            Registry.register(biomes, BiomeKeys.PLAINS,
                    BuiltinRegistries.createWrapperLookup().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        }
        return new ProtoChunk(new ChunkPos(2, 3), upgrade, HeightLimitView.create(-64, 384), biomes, null);
    }

    private static NbtCompound snapshot() {
        var nbt = new NbtCompound();
        nbt.putInt("xPos", 2); nbt.putInt("zPos", 3); nbt.putLong("LastUpdate", 1); nbt.putLong("InhabitedTime", 0);
        nbt.putString("blocks", "generated stone and grass"); nbt.putString("post", "pending generated work");
        return nbt;
    }
}
