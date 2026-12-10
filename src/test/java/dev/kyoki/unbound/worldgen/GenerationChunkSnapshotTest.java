package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.math.BigInteger;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.structure.StructureKeys;
import net.minecraft.world.tick.OrderedTick;
import org.junit.jupiter.api.Test;

class GenerationChunkSnapshotTest {
    @Test void derivedStageCodecPreservesCompleteNativeStateAndItsExplicitSourceContext() throws Exception {
        var sampling = new WorldgenSampling(0x7370696c6cL);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ONE, BigInteger.ONE.negate()));
        var unrelated = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.TEN, BigInteger.TEN));
        var biomes = biomes();
        Registry<net.minecraft.world.gen.structure.Structure> registry = new SimpleRegistry<>(RegistryKeys.STRUCTURE, Lifecycle.stable());
        var temple = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var monument = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        Registry.register(registry, StructureKeys.DESERT_PYRAMID, temple); Registry.register(registry, StructureKeys.MONUMENT, monument);
        var structures = new StructureContext(null, new DynamicRegistryManager.ImmutableImpl(List.of(registry)), null);
        for (var stage : List.of(ChunkStatus.CARVERS, ChunkStatus.FEATURES)) {
            var height = sampling.logical.generationBand(); var upgrade = new NbtCompound(); var indices = new NbtCompound();
            indices.putIntArray("0", new int[]{1, 2, 3}); upgrade.put("Indices", indices); upgrade.putInt("Sides", 1);
            var source = new ProtoChunk(new ChunkPos(2, -3), new UpgradeData(upgrade, height), height, biomes, null);
            source.setStatus(stage); var pos = source.getPos().getBlockPos(3, 70, 5); var pendingPos = pos.east();
            source.setBlockState(pos, Blocks.CHEST.getDefaultState(), false);
            var chest = new ChestBlockEntity(pos, Blocks.CHEST.getDefaultState());
            chest.setStack(0, new ItemStack(Items.DIAMOND, 7)); source.setBlockEntity(chest);
            var pending = new NbtCompound(); pending.putString("id", "DUMMY");
            pending.putInt("x", pendingPos.getX()); pending.putInt("y", pendingPos.getY()); pending.putInt("z", pendingPos.getZ());
            pending.putString("fixture", "pending"); source.addPendingBlockEntityNbt(pending);
            source.setBlockState(pos.up(), Blocks.GLOWSTONE.getDefaultState(), false);
            source.setBlockState(pos.down(), Blocks.WATER.getDefaultState(), false);
            mutableBiomes(source).swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.DESERT));
            source.setStructureStart(temple, new StructureStart(temple, source.getPos(), 3,
                    new StructurePiecesList(List.of(new DesertTempleGenerator(Random.create(7), source.getPos().getStartX(), source.getPos().getStartZ())))));
            var base = GenerationMonumentCloneTest.nativeBase(context, source.getPos());
            source.setStructureStart(monument, new StructureStart(monument, source.getPos(), 5, new StructurePiecesList(List.of(base))));
            source.addStructureReference(temple, new ChunkPos(-4, 9).toLong()); source.addStructureReference(monument, source.getPos().toLong());
            source.getOrCreateCarvingMask(GenerationStep.Carver.AIR).set(2, 70, 3);
            for (int i = 0; i < 3; i++) {
                var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.putInt("fixture", i); source.addEntity(entity);
                var at = pos.add(i, 2, 0);
                source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, at, 31 - i, 5 + i));
                source.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.WATER, at, 29 - i, 7 + i));
                source.markBlockForPostProcessing(at);
            }
            net.minecraft.world.chunk.Chunk.getList(source.getPostProcessingLists(), 0);
            Heightmap.populateHeightmaps(source, java.util.EnumSet.allOf(Heightmap.Type.class));
            source.setInhabitedTime(1234567); source.setNeedsSaving(false);
            var snapshot = context.call(() -> GenerationChunkSnapshot.capture(source, biomes, structures));
            var scope = UUID.randomUUID(); var encoded = snapshot.stageNbt(scope); var original = encoded.copy();
            var bytes = new ByteArrayOutputStream(); NbtIo.write(encoded, new DataOutputStream(bytes));
            var read = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
            var restored = unrelated.call(() -> GenerationChunkSnapshot.fromStageNbt(read, scope, source.getPos(), stage, context, biomes, structures));
            assertEquals(original, restored.stageNbt(scope), "every snapshot field survives actual NBT bytes");
            read.getList("entities", NbtElement.COMPOUND_TYPE).getCompound(0).putInt("fixture", 99);
            read.getCompound("upgrade").putString("fixture", "changed input");
            var first = restored.instantiate(); var second = unrelated.call(restored::instantiate);
            assertEquals(original, restored.stageNbt(scope), "decoded data never borrows mutable input NBT");
            assertSame(stage, first.getStatus()); assertEquals(1234567, first.getInhabitedTime()); assertFalse(first.needsSaving());
            assertEquals(source.getUpgradeData().toNbt(), first.getUpgradeData().toNbt());
            for (int i = 0; i < source.countVerticalSections(); i++) {
                for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++)
                    assertSame(source.getSection(i).getBlockState(x, y, z), first.getSection(i).getBlockState(x, y, z));
                for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                    assertEquals(source.getSection(i).getBiome(x, y, z), first.getSection(i).getBiome(x, y, z));
                assertEquals(source.getPostProcessingLists()[i] == null, first.getPostProcessingLists()[i] == null);
                if (source.getPostProcessingLists()[i] != null) assertArrayEquals(source.getPostProcessingLists()[i].toShortArray(), first.getPostProcessingLists()[i].toShortArray());
            }
            for (var entry : source.getHeightmaps()) assertArrayEquals(entry.getValue().asLongArray(), first.getHeightmap(entry.getKey()).asLongArray());
            assertArrayEquals(source.getCarvingMask(GenerationStep.Carver.AIR).getMask(), first.getCarvingMask(GenerationStep.Carver.AIR).getMask());
            assertEquals(source.getEntities(), first.getEntities()); assertEquals(pending, first.getPackedBlockEntityNbt(pendingPos));
            assertEquals(chest.createNbtWithIdentifyingData(), first.getBlockEntity(pos).createNbtWithIdentifyingData());
            assertEquals(source.getTickSchedulers().blocks().toNbt(0, block -> Registries.BLOCK.getId(block).toString()), first.getTickSchedulers().blocks().toNbt(0, block -> Registries.BLOCK.getId(block).toString()));
            assertEquals(source.getTickSchedulers().fluids().toNbt(0, fluid -> Registries.FLUID.getId(fluid).toString()), first.getTickSchedulers().fluids().toNbt(0, fluid -> Registries.FLUID.getId(fluid).toString()));
            for (var structure : List.of(temple, monument)) {
                assertEquals(source.getStructureStart(structure).toNbt(structures, source.getPos()), first.getStructureStart(structure).toNbt(structures, source.getPos()));
                assertEquals(source.getStructureReferences(structure), first.getStructureReferences(structure));
            }
            assertEquals(GenerationMonumentCloneTest.rooms(base, structures), GenerationMonumentCloneTest.rooms(GenerationMonumentCloneTest.base(first, monument), structures),
                    "monument room regeneration uses the explicitly supplied context outside its original thread scope");
            first.setBlockState(pos.up(), Blocks.GOLD_BLOCK.getDefaultState(), false);
            ((ChestBlockEntity)first.getBlockEntity(pos)).setStack(0, ItemStack.EMPTY); first.getEntities().clear();
            first.getStructureStart(temple).getChildren().get(0).translate(100, 0, 0); first.getStructureReferences(temple).clear();
            assertTrue(second.getBlockState(pos.up()).isOf(Blocks.GLOWSTONE)); assertEquals(7, ((ChestBlockEntity)second.getBlockEntity(pos)).getStack(0).getCount());
            assertEquals(3, second.getEntities().size()); assertEquals(1, second.getStructureReferences(temple).size());
            assertEquals(original, restored.stageNbt(scope));
        }
    }

    @Test void scopedSpillUsesSparseMasksWithExactDenseAndEmptyFallbacks() {
        var sampling = new WorldgenSampling(37);
        var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var biomes = biomes();
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var source = empty(biomes);
        var scope = UUID.randomUUID();
        var kind = GenerationStep.Carver.AIR;
        for (var words : List.of(new long[0], new long[1536], new long[]{-1L, -1L})) {
            if (words.length == 1536) {
                words[0] = 1L;
                words[3] = 0x1200ff0000000042L;
                words[1535] = Long.MIN_VALUE;
            }
            source.setCarvingMask(kind, new net.minecraft.world.gen.carver.CarvingMask(words, source.getBottomY()));
            var snapshot = context.call(() -> GenerationChunkSnapshot.capture(source, biomes, structures));
            var encoded = snapshot.stageNbt(scope);
            var masks = encoded.getCompound("masks");
            if (words.length == 2) assertTrue(masks.contains(kind.name(), NbtElement.LONG_ARRAY_TYPE));
            else {
                assertTrue(masks.contains(kind.name(), NbtElement.BYTE_ARRAY_TYPE));
                assertTrue(masks.getByteArray(kind.name()).length <= 32);
                if (words.length != 0) {
                    var corrupt = encoded.copy();
                    byte[] complete = masks.getByteArray(kind.name());
                    corrupt.getCompound("masks").putByteArray(kind.name(), java.util.Arrays.copyOf(complete, complete.length - 1));
                    assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(
                            corrupt, scope, source.getPos(), ChunkStatus.CARVERS, context, biomes, structures));
                }
            }
            var restored = GenerationChunkSnapshot.fromStageNbt(encoded, scope, source.getPos(),
                    ChunkStatus.CARVERS, context, biomes, structures);
            assertArrayEquals(words, restored.instantiate().getCarvingMask(kind).getMask());
            assertEquals(encoded, restored.stageNbt(scope));
        }
    }

    @Test void derivedStageCodecRejectsWrongOwnersStagesBoundsAndPartialPalettes() {
        var sampling = new WorldgenSampling(37); var context = sampling.logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        var biomes = biomes(); var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var source = empty(biomes); var snapshot = context.call(() -> GenerationChunkSnapshot.capture(source, biomes, structures));
        var scope = UUID.randomUUID(); var encoded = snapshot.stageNbt(scope);
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(encoded, UUID.randomUUID(), source.getPos(), ChunkStatus.CARVERS, context, biomes, structures));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(encoded, scope, new ChunkPos(1, 0), ChunkStatus.CARVERS, context, biomes, structures));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(encoded, scope, source.getPos(), ChunkStatus.FEATURES, context, biomes, structures));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(encoded, scope, source.getPos(), ChunkStatus.FULL, context, biomes, structures));
        for (String key : List.of("format", "generator_version", "bottom", "height", "seed", "dimension", "profile", "sections", "block_ticks", "post")) {
            var missing = encoded.copy(); missing.remove(key);
            assertThrows(RuntimeException.class, () -> GenerationChunkSnapshot.fromStageNbt(missing, scope, source.getPos(), ChunkStatus.CARVERS, context, biomes, structures), key);
        }
        var badHeight = encoded.copy(); badHeight.getCompound("heightmaps").putLongArray(Heightmap.Type.WORLD_SURFACE_WG.name(), new long[]{1});
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(badHeight, scope, source.getPos(), ChunkStatus.CARVERS, context, biomes, structures));
        var badPalette = encoded.copy(); var blockPalette = badPalette.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).getCompound("blocks");
        blockPalette.getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "unbound:no_such_block");
        assertThrows(RuntimeException.class, () -> GenerationChunkSnapshot.fromStageNbt(badPalette, scope, source.getPos(), ChunkStatus.CARVERS, context, biomes, structures));
        var otherSeed = new WorldgenSampling(38).logical.context(dev.kyoki.unbound.frame.FrameState.zero(WorldgenSampling.SPACE));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkSnapshot.fromStageNbt(encoded, scope, source.getPos(), ChunkStatus.CARVERS, otherSeed, biomes, structures));
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(registry, BiomeKeys.PLAINS, lookup.getOrThrow(BiomeKeys.PLAINS).value());
        Registry.register(registry, BiomeKeys.DESERT, lookup.getOrThrow(BiomeKeys.DESERT).value());
        Registry.register(registry, BiomeKeys.FOREST, lookup.getOrThrow(BiomeKeys.FOREST).value());
        Registry.register(registry, BiomeKeys.TAIGA, lookup.getOrThrow(BiomeKeys.TAIGA).value());
        Registry.register(registry, BiomeKeys.SWAMP, lookup.getOrThrow(BiomeKeys.SWAMP).value());
        Registry.register(registry, BiomeKeys.RIVER, lookup.getOrThrow(BiomeKeys.RIVER).value());
        Registry.register(registry, BiomeKeys.OCEAN, lookup.getOrThrow(BiomeKeys.OCEAN).value());
        Registry.register(registry, BiomeKeys.SAVANNA, lookup.getOrThrow(BiomeKeys.SAVANNA).value());
        Registry.register(registry, BiomeKeys.WINDSWEPT_HILLS, lookup.getOrThrow(BiomeKeys.WINDSWEPT_HILLS).value());
        Registry.register(registry, BiomeKeys.THE_VOID, lookup.getOrThrow(BiomeKeys.THE_VOID).value());
        return registry;
    }

    @Test void separateFeatureOwnersCannotMutateEachOtherOrTheCarversSnapshot() {
        Registry<Biome> biomes = biomes();
        var source = new ProtoChunk(new ChunkPos(2, -3), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), biomes, null);
        source.setStatus(ChunkStatus.CARVERS);
        BlockPos pos = source.getPos().getBlockPos(2, 70, 3);
        source.setBlockState(pos, Blocks.STONE.getDefaultState(), false);
        var biomeData = source.getSection(source.getSectionIndex(70)).getBiomeContainer();
        @SuppressWarnings("unchecked") var mutableBiomes = (net.minecraft.world.chunk.PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>) biomeData;
        mutableBiomes.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.DESERT));
        source.markBlockForPostProcessing(pos);
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, pos, 10, 3));
        source.getOrCreateCarvingMask(GenerationStep.Carver.AIR).set(2, 70, 3);
        var mob = new NbtCompound(); mob.putString("id", "minecraft:armor_stand"); mob.putString("CustomName", "generated"); source.addEntity(mob);
        var context = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, context);
        source.setBlockState(pos, Blocks.GOLD_BLOCK.getDefaultState(), false);
        mutableBiomes.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.PLAINS));
        mob.putString("CustomName", "mutated source");
        ProtoChunk first = snapshot.instantiate(), second = snapshot.instantiate();
        assertTrue(first.getBlockState(pos).isOf(Blocks.STONE));
        assertEquals(BiomeKeys.DESERT, first.getSection(first.getSectionIndex(70)).getBiome(1, 1, 1).getKey().orElseThrow());
        assertEquals(1, first.getBlockTickScheduler().getTickCount());
        assertEquals("generated", first.getEntities().get(0).getString("CustomName"));
        assertTrue(first.getCarvingMask(GenerationStep.Carver.AIR).get(2, 70, 3));
        assertArrayEquals(source.getHeightmap(Heightmap.Type.WORLD_SURFACE_WG).asLongArray(), second.getHeightmap(Heightmap.Type.WORLD_SURFACE_WG).asLongArray());
        first.setBlockState(pos, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        first.getEntities().get(0).putString("CustomName", "mutated owner");
        first.getPostProcessingLists()[first.getSectionIndex(70)].clear();
        @SuppressWarnings("unchecked") var ownerBiomes = (net.minecraft.world.chunk.PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>) first.getSection(first.getSectionIndex(70)).getBiomeContainer();
        ownerBiomes.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.PLAINS));
        first.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.GOLD_BLOCK, pos.add(1, 0, 0), 20, 4));
        first.getOrCreateCarvingMask(GenerationStep.Carver.AIR).set(4, 70, 4);
        assertTrue(second.getBlockState(pos).isOf(Blocks.STONE));
        assertEquals("generated", second.getEntities().get(0).getString("CustomName"));
        assertEquals(1, second.getPostProcessingLists()[second.getSectionIndex(70)].size());
        assertEquals(1, second.getBlockTickScheduler().getTickCount());
        assertEquals(BiomeKeys.DESERT, second.getSection(second.getSectionIndex(70)).getBiome(1, 1, 1).getKey().orElseThrow());
        assertFalse(second.getCarvingMask(GenerationStep.Carver.AIR).get(4, 70, 4));
        assertTrue(snapshot.instantiate().getBlockState(pos).isOf(Blocks.STONE));
    }

    @Test void pristineFeatureHeightmapsRemainPrivateAndDoNotPrimeTerrainDonors() throws Exception {
        var biomes = biomes();
        var pos = new ChunkPos(-2, -3);
        var source = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), biomes, null);
        source.setStatus(ChunkStatus.SURFACE);
        var stone = pos.getBlockPos(3, -1, 5);
        source.setBlockState(stone, Blocks.STONE.getDefaultState(), false);
        source.setBlockState(stone.up(8), Blocks.OAK_LEAVES.getDefaultState(), false);
        source.setBlockState(pos.getBlockPos(4, 15, 5), Blocks.WATER.getDefaultState(), false);
        source.setBlockState(pos.getBlockPos(5, 16, 5), Blocks.CAVE_AIR.getDefaultState(), false);
        source.setStatus(ChunkStatus.CARVERS);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var types = ChunkStatus.FEATURES.getHeightmapTypes();
        var oracle = snapshot.instantiate();
        Heightmap.populateHeightmaps(oracle, types);
        long reserved = snapshot.retainedBytes();
        var opened = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            java.util.function.Supplier<ProtoChunk> center = () -> {
                var view = snapshot.featureView();
                try {
                    assertTrue(opened.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(failure);
                }
                snapshot.primePristineFeatureHeights(view, true);
                return view;
            };
            var firstOwner = CompletableFuture.supplyAsync(center, workers);
            var secondOwner = CompletableFuture.supplyAsync(center, workers);
            opened.countDown();
            var first = firstOwner.get(5, TimeUnit.SECONDS);
            var second = secondOwner.get(5, TimeUnit.SECONDS);
            var donor = snapshot.featureView();
            for (var type : types) {
                assertArrayEquals(oracle.getHeightmap(type).asLongArray(), first.getHeightmap(type).asLongArray());
                assertArrayEquals(oracle.getHeightmap(type).asLongArray(), second.getHeightmap(type).asLongArray());
                assertNotSame(first.getHeightmap(type).asLongArray(), second.getHeightmap(type).asLongArray());
                assertFalse(donor.hasHeightmap(type), "a neighboring feature view keeps native lazy priming");
            }
            first.setBlockState(stone.up(32), Blocks.GOLD_BLOCK.getDefaultState(), false);
            assertEquals(stone.getY() + 32, first.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, 3, 5));
            assertEquals(stone.getY() + 8, second.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, 3, 5));

            donor.setBlockState(stone.up(48), Blocks.STONE.getDefaultState(), false);
            snapshot.primePristineFeatureHeights(donor, false);
            assertEquals(stone.getY() + 48, donor.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, 3, 5),
                    "an unproven caller retains the native scan of its own geometry");
            assertEquals(reserved, snapshot.retainedBytes(), "lazy publication must fit the initially reserved charge");
        } finally {
            opened.countDown();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void liveAndPendingBlockEntitiesAndStructurePiecesAreDeepCopies() {
        Registry<Biome> biomes = biomes();
        var source = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), biomes, null);
        source.setStatus(ChunkStatus.CARVERS);
        BlockPos pos = new BlockPos(3, 70, 5);
        source.setBlockState(pos, Blocks.CHEST.getDefaultState(), false);
        var chest = new ChestBlockEntity(pos, Blocks.CHEST.getDefaultState());
        chest.setStack(0, new ItemStack(Items.DIAMOND, 7)); source.setBlockEntity(chest);
        var pending = new NbtCompound(); pending.putString("id", "DUMMY"); pending.putInt("x", 4); pending.putInt("y", 70); pending.putInt("z", 5); source.addPendingBlockEntityNbt(pending);
        var structure = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var piece = new DesertTempleGenerator(Random.create(1), 0, 0);
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
        source.addStructureReference(structure, new ChunkPos(2, 3).toLong());
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var first = snapshot.instantiate(); var second = snapshot.instantiate();
        ((ChestBlockEntity) first.getBlockEntity(pos)).setStack(0, ItemStack.EMPTY);
        first.getBlockEntityNbts().get(new BlockPos(4, 70, 5)).putString("custom", "changed");
        first.getStructureStart(structure).getChildren().get(0).translate(100, 0, 0);
        first.getStructureReferences(structure).clear();
        assertEquals(7, ((ChestBlockEntity) second.getBlockEntity(pos)).getStack(0).getCount());
        assertFalse(second.getBlockEntityNbts().get(new BlockPos(4, 70, 5)).contains("custom"));
        assertEquals(piece.getBoundingBox().getMinX(), second.getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinX());
        assertEquals(1, second.getStructureReferences(structure).size());
        assertEquals(7, chest.getStack(0).getCount());
    }

    @Test void anAllAirSnapshotCanExpandItsPaletteWithoutChangingItsSource() {
        var biomes = biomes(); var source = empty(biomes);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var owner = snapshot.instantiate();
        var pos = new BlockPos(2, 70, 3);
        assertDoesNotThrow(() -> owner.setBlockState(pos, Blocks.STONE.getDefaultState(), false));
        assertTrue(owner.getBlockState(pos).isOf(Blocks.STONE));
        assertTrue(source.getBlockState(pos).isAir());
        assertTrue(snapshot.instantiate().getBlockState(pos).isAir());
    }

    @Test void completedFeaturesKeepTheirStageAndPrivatePopulationState() {
        var biomes = biomes(); var source = empty(biomes);
        var pos = new BlockPos(2, 70, 3);
        source.setBlockState(pos, Blocks.GLOWSTONE.getDefaultState(), false);
        source.markBlockForPostProcessing(pos);
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.GLOWSTONE, pos, 10, 3));
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); source.addEntity(entity);
        source.setStatus(ChunkStatus.FEATURES);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes,
                new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var first = snapshot.instantiate(); var second = snapshot.instantiate();
        assertEquals(ChunkStatus.FEATURES, first.getStatus(), "completed terrain stays at the FEATURES barrier");
        first.setBlockState(pos, Blocks.AIR.getDefaultState(), false);
        first.getEntities().clear();
        first.getPostProcessingLists()[first.getSectionIndex(pos.getY())].clear();
        first.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, pos.up(), 20, 4));
        assertTrue(second.getBlockState(pos).isOf(Blocks.GLOWSTONE));
        assertEquals(1, second.getEntities().size());
        assertEquals(1, second.getPostProcessingLists()[second.getSectionIndex(pos.getY())].size());
        assertEquals(1, second.getBlockTickScheduler().getTickCount());
        assertTrue(snapshot.instantiate().getBlockState(pos).isOf(Blocks.GLOWSTONE));
    }

    @Test void lightingShellsShareImmutableSectionsWhileMutableRecipientsOwnTheirPalettes() {
        var biomes = biomes(); var source = empty(biomes); var pos = new BlockPos(2, 70, 3);
        source.setBlockState(pos, Blocks.STONE.getDefaultState(), false);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var firstLight = snapshot.lightingView(); var secondLight = snapshot.lightingView();
        var owner = snapshot.instantiate();
        int section = firstLight.getSectionIndex(pos.getY());
        assertNotSame(firstLight.getSectionArray(), secondLight.getSectionArray(), "each native shell owns its array and surface cache");
        assertNotSame(firstLight.getChunkSkyLight(), secondLight.getChunkSkyLight());
        assertSame(firstLight.getSection(section), secondLight.getSection(section), "read-only native lighting does not repeat the palette copy");
        assertNotSame(firstLight.getSection(section), owner.getSection(section), "mutable recipients always deep-copy sections");
        assertThrows(UnsupportedOperationException.class, () -> firstLight.setBlockState(pos, Blocks.GOLD_BLOCK.getDefaultState(), false));
        source.setBlockState(pos, Blocks.GOLD_BLOCK.getDefaultState(), false);
        owner.setBlockState(pos, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var states = Registries.BLOCK.stream().map(block -> block.getDefaultState()).distinct().limit(40).toList();
        for (int i = 0; i < states.size(); i++)
            owner.setBlockState(new BlockPos(i % 16, 72 + i / 16, 6), states.get(i), false);
        mutableBiomes(owner).swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.DESERT));
        firstLight.refreshSurfaceY(); secondLight.refreshSurfaceY();
        assertTrue(firstLight.getBlockState(pos).isOf(Blocks.STONE));
        assertTrue(secondLight.getBlockState(new BlockPos(0, 73, 6)).isAir());
        assertEquals(biomes.entryOf(BiomeKeys.PLAINS), mutableBiomes(secondLight).get(1, 1, 1));
        assertTrue(snapshot.instantiate().getBlockState(pos).isOf(Blocks.STONE));
    }

    @Test void metadataHeavyLightingShellKeepsNativeGeometryQueriesWithoutCloningPopulationRecords() {
        var biomes = biomes(); var height = HeightLimitView.create(-64, 384);
        var upgrade = new NbtCompound(); var indices = new NbtCompound();
        indices.putIntArray("0", new int[]{1, 2, 3}); upgrade.put("Indices", indices); upgrade.putInt("Sides", 1);
        var source = new ProtoChunk(new ChunkPos(0, 0), new UpgradeData(upgrade, height), height, biomes, null);
        source.setStatus(ChunkStatus.CARVERS);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            if ((x + z) % 3 != 0) source.setBlockState(new BlockPos(x, 95, z), Blocks.STONE.getDefaultState(), false);
        var chestPos = new BlockPos(3, 70, 5); var pendingPos = chestPos.east();
        source.setBlockState(chestPos, Blocks.CHEST.getDefaultState(), false);
        var chest = new ChestBlockEntity(chestPos, Blocks.CHEST.getDefaultState());
        chest.setStack(0, new ItemStack(Items.DIAMOND, 7)); source.setBlockEntity(chest);
        var pending = new NbtCompound(); pending.putString("id", "DUMMY");
        pending.putInt("x", pendingPos.getX()); pending.putInt("y", pendingPos.getY()); pending.putInt("z", pendingPos.getZ());
        source.addPendingBlockEntityNbt(pending);
        source.setBlockState(new BlockPos(5, 70, 5), Blocks.WATER.getDefaultState(), false);
        source.setBlockState(new BlockPos(6, 70, 5), Blocks.GLOWSTONE.getDefaultState(), false);
        source.setBlockState(new BlockPos(7, 70, 5), Blocks.OAK_SLAB.getDefaultState(), false);
        var structure = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2,
                new StructurePiecesList(List.of(new DesertTempleGenerator(Random.create(1), 0, 0)))));
        source.addStructureReference(structure, new ChunkPos(2, 3).toLong());
        source.getOrCreateCarvingMask(GenerationStep.Carver.AIR).set(2, 70, 3);
        for (int i = 0; i < 32; i++) {
            var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.putInt("fixture", i); source.addEntity(entity);
            var at = new BlockPos(i % 16, 72 + i / 16, 6);
            source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, at, 10 + i, i));
            source.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.WATER, at, 10 + i, i));
            source.markBlockForPostProcessing(at);
        }
        source.setStatus(ChunkStatus.FEATURES);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var light = snapshot.lightingView(); var full = snapshot.instantiate();
        assertEquals(source.getPos(), light.getPos()); assertEquals(source.getStatus(), light.getStatus());
        assertEquals(source.getBottomY(), light.getBottomY()); assertEquals(source.getHeight(), light.getHeight());
        source.refreshSurfaceY(); light.refreshSurfaceY();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            assertEquals(source.getChunkSkyLight().get(x, z), light.getChunkSkyLight().get(x, z));
            for (int y : new int[]{-65, -64, 69, 70, 71, 94, 95, 96, 319, 320}) {
                var at = new BlockPos(x, y, z);
                assertSame(source.getBlockState(at), light.getBlockState(at));
                assertSame(source.getFluidState(at), light.getFluidState(at));
                assertEquals(source.getBlockState(at).getOpacity(source, at), light.getBlockState(at).getOpacity(light, at));
            }
        }
        var sourceEmitters = new java.util.HashMap<BlockPos, net.minecraft.block.BlockState>();
        var lightEmitters = new java.util.HashMap<BlockPos, net.minecraft.block.BlockState>();
        source.forEachLightSource((at, state) -> sourceEmitters.put(at.toImmutable(), state));
        light.forEachLightSource((at, state) -> lightEmitters.put(at.toImmutable(), state));
        assertFalse(sourceEmitters.isEmpty()); assertEquals(sourceEmitters, lightEmitters);
        assertEquals(chest.createNbtWithIdentifyingData(), light.getBlockEntity(chestPos).createNbtWithIdentifyingData());
        assertNotSame(chest, light.getBlockEntity(chestPos)); assertEquals(pending, light.getPackedBlockEntityNbt(pendingPos));
        assertNotSame(pending, light.getPackedBlockEntityNbt(pendingPos));
        assertTrue(light.getStructureStarts().isEmpty()); assertTrue(light.getStructureReferences().isEmpty());
        assertTrue(light.getEntities().isEmpty()); assertTrue(light.getHeightmaps().isEmpty());
        assertNull(light.getCarvingMask(GenerationStep.Carver.AIR));
        assertEquals(0, light.getBlockTickScheduler().getTickCount()); assertEquals(0, light.getFluidTickScheduler().getTickCount());
        assertTrue(java.util.Arrays.stream(light.getPostProcessingLists()).allMatch(java.util.Objects::isNull));
        assertEquals(UpgradeData.NO_UPGRADE_DATA.toNbt(), light.getUpgradeData().toNbt());
        assertTrue(full.getStructureStart(structure).hasChildren()); assertEquals(1, full.getStructureReferences(structure).size());
        assertEquals(32, full.getEntities().size()); assertFalse(full.getHeightmaps().isEmpty());
        assertTrue(full.getCarvingMask(GenerationStep.Carver.AIR).get(2, 70, 3));
        assertEquals(32, full.getBlockTickScheduler().getTickCount()); assertEquals(32, full.getFluidTickScheduler().getTickCount());
        assertEquals(32, full.getPostProcessingLists()[full.getSectionIndex(72)].size());
        assertEquals(source.getUpgradeData().toNbt(), full.getUpgradeData().toNbt());
        assertEquals(32, snapshot.instantiate().getEntities().size(), "lighting must leave the complete immutable snapshot intact");
    }

    @Test void aNonuniformBlockPaletteCanGrowPastArrayCapacityWithoutMutatingItsSource() {
        var biomes = biomes(); var source = empty(biomes); var pos = new BlockPos(2, 70, 3);
        source.setBlockState(pos, Blocks.STONE.getDefaultState(), false);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var owner = snapshot.instantiate();
        var states = Registries.BLOCK.stream().map(block -> block.getDefaultState()).distinct().limit(40).toList();
        assertEquals(40, states.size());
        for (int i = 0; i < states.size(); i++) {
            var write = new BlockPos(i % 16, 72 + i / 16, 6);
            var state = states.get(i);
            assertDoesNotThrow(() -> owner.setBlockState(write, state, false));
            assertEquals(state, owner.getBlockState(write));
            assertTrue(source.getBlockState(write).isAir());
        }
        assertTrue(source.getBlockState(pos).isOf(Blocks.STONE));
        assertTrue(snapshot.instantiate().getBlockState(new BlockPos(0, 73, 6)).isAir());
    }

    @Test void aNonuniformBiomePaletteCanGrowBeyondItsCopiedCapacity() {
        var biomes = biomes(); var source = empty(biomes);
        mutableBiomes(source).swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.DESERT));
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var owner = snapshot.instantiate();
        var values = biomes.streamEntries().toList();
        assertTrue(values.size() > 8);
        for (int i = 0; i < values.size(); i++) {
            int x = i % 4, z = i / 4;
            assertDoesNotThrow(() -> mutableBiomes(owner).swapUnsafe(x, 2, z, values.get(x + 4 * z)));
            assertEquals(values.get(i), mutableBiomes(owner).get(x, 2, z));
            assertEquals(biomes.entryOf(BiomeKeys.PLAINS), mutableBiomes(source).get(x, 2, z));
        }
        assertEquals(biomes.entryOf(BiomeKeys.DESERT), mutableBiomes(source).get(1, 1, 1));
        assertEquals(biomes.entryOf(BiomeKeys.PLAINS), mutableBiomes(snapshot.instantiate()).get(0, 2, 0));
    }

    @Test void carversPaletteProjectionMatchesBiomesAcrossTranslatedPartialWindowsWithoutImportingTerrain() {
        var biomes = biomes(); var source = empty(biomes);
        var values = biomes.streamEntries().filter(entry -> !entry.matchesKey(BiomeKeys.THE_VOID)).toList();
        for (int i = 0; i < source.countVerticalSections(); i++) {
            @SuppressWarnings("unchecked") var palette = (net.minecraft.world.chunk.PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>)source.getSection(i).getBiomeContainer();
            for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                palette.swapUnsafe(x, y, z, values.get((i + x + 2 * y + 3 * z) % values.size()));
        }
        source.setStatus(ChunkStatus.BIOMES);
        var expectedBiomes = new GenerationRawSource.BiomeSnapshot(source);
        source.setStatus(ChunkStatus.CARVERS);
        source.setBlockState(new BlockPos(2, 70, 3), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        mutableBiomes(source).swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.THE_VOID));
        for (int dy : new int[]{0, -256, 256}) for (int targetHeight : new int[]{128, 448}) {
            var height = HeightLimitView.create(dy - 96, targetHeight);
            var target = new ProtoChunk(source.getPos(), UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
            var expected = new ProtoChunk(source.getPos(), UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
            target.setStatus(ChunkStatus.STRUCTURE_REFERENCES);
            var sentinel = new BlockPos(2, height.getBottomY() + 35, 3);
            target.setBlockState(sentinel, Blocks.GOLD_BLOCK.getDefaultState(), false);
            var blockPalettes = java.util.Arrays.stream(target.getSectionArray()).map(net.minecraft.world.chunk.ChunkSection::getBlockStateContainer).toList();
            expectedBiomes.projectTo(expected, dy, biomes);
            snapshot.projectBiomesTo(target, dy);
            assertSame(ChunkStatus.STRUCTURE_REFERENCES, target.getStatus());
            assertTrue(target.getBlockState(sentinel).isOf(Blocks.GOLD_BLOCK));
            for (int i = 0; i < target.countVerticalSections(); i++) {
                assertSame(blockPalettes.get(i), target.getSection(i).getBlockStateContainer(), "biome reuse preserves the recipient's actual block palette");
                for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                    assertEquals(expected.getSection(i).getBiome(x, y, z), target.getSection(i).getBiome(x, y, z));
            }
            assertEquals(biomes.entryOf(BiomeKeys.THE_VOID), target.getSection(0).getBiome(0, 0, 0));
            assertTrue(target.getBlockState(new BlockPos(2, dy + 70, 3)).isAir(), "cached terrain must never be imported with its biome palettes");
            @SuppressWarnings("unchecked") var mutated = (net.minecraft.world.chunk.PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>)target.getSection(2).getBiomeContainer();
            mutated.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.THE_VOID));
            snapshot.projectBiomesTo(target, dy);
            assertEquals(expected.getSection(2).getBiome(1, 1, 1), target.getSection(2).getBiome(1, 1, 1), "each projection owns deep mutable palettes");
        }
        assertEquals(values.get(0), snapshot.instantiate().getSection(0).getBiome(0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> snapshot.projectBiomesTo(source, 1));
    }

    @Test void terrainReadsMatchNativeFeatureInputWithoutAChunkView() {
        var biomes = biomes();
        var column = new ChunkPos(-3, -7);
        var height = HeightLimitView.create(-64, 384);
        var source = new ProtoChunk(column, UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var type = Heightmap.Type.OCEAN_FLOOR_WG;
        source.setStatus(ChunkStatus.CARVERS);
        var unprimed = GenerationChunkSnapshot.capture(source, biomes, structures);
        assertNull(unprimed.primedTopY(type, column.getStartX(), column.getStartZ()));
        assertFalse(source.hasHeightmap(type));
        source.setStatus(ChunkStatus.SURFACE);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if ((x + z) % 5 != 0)
                source.setBlockState(column.getBlockPos(x, -62 + x * 2 + z * 4, z), Blocks.STONE.getDefaultState(), false);
        }
        source.setStatus(ChunkStatus.CARVERS);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, structures);
        var featureInput = snapshot.featureView();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int y = -62 + x * 2 + z * 4;
            var at = column.getBlockPos(x, y, z);
            assertEquals(featureInput.sampleHeightmap(type, x, z) + 1, snapshot.primedTopY(type, at.getX(), at.getZ()));
            for (int sampleY : new int[]{y, y + 1, height.getBottomY() - 1, height.getTopY() - 1, height.getTopY()}) {
                var sample = at.withY(sampleY);
                assertSame(featureInput.getBlockState(sample), snapshot.blockState(sample));
            }
        }
        var edited = column.getBlockPos(1, -60, 0);
        featureInput.setBlockState(edited, Blocks.AIR.getDefaultState(), false);
        assertTrue(featureInput.getBlockState(edited).isAir());
        assertTrue(snapshot.blockState(edited).isOf(Blocks.STONE));
    }

    private static ProtoChunk empty(Registry<Biome> biomes) {
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), biomes, null);
        chunk.setStatus(ChunkStatus.CARVERS);
        return chunk;
    }

    @SuppressWarnings("unchecked")
    private static net.minecraft.world.chunk.PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>> mutableBiomes(ProtoChunk chunk) {
        return (net.minecraft.world.chunk.PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>) chunk.getSection(chunk.getSectionIndex(70)).getBiomeContainer();
    }
}
