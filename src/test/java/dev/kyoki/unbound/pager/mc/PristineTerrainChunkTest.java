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
