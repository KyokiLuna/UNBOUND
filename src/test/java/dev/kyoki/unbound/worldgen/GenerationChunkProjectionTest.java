package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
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
import net.minecraft.world.gen.structure.StructureKeys;
import net.minecraft.world.tick.OrderedTick;
import org.junit.jupiter.api.Test;

class GenerationChunkProjectionTest {
    @Test void beforeTerrainProjectionHasTheSameFinalNativeHeightmapsAcrossSourceStrataAndEndVoid() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        var far = dev.kyoki.unbound.spatial.ExactInteger.TEN.pow(30);
        for (int scenario = 0; scenario < 4; scenario++) {
            var generator = DimensionGenerationProfileTest.generator(scenario < 2 ? "overworld" : "end");
            var space = new dev.kyoki.unbound.spatial.SpaceId(generator.logicalDimension().toString());
            var originY = scenario == 1 ? far.negate() : scenario == 3 ? far : dev.kyoki.unbound.spatial.ExactInteger.ZERO;
            var context = generator.context(new dev.kyoki.unbound.frame.FrameState(dev.kyoki.unbound.spatial.SimulationOrigin.zero(space), originY));
            var band = generator.generationBand(); var source = chunk(biomes, band.getBottomY(), band.getHeight());
            source.setBlockState(new BlockPos(2, 10, 3), Blocks.STONE.getDefaultState(), false); source.setStatus(ChunkStatus.FEATURES);
            var complete = chunk(biomes, -32, 128); var deferred = chunk(biomes, -32, 128);
            for (var target : List.of(complete, deferred)) {
                target.setBlockState(new BlockPos(2, 80, 3), Blocks.GOLD_BLOCK.getDefaultState(), false);
                Heightmap.populateHeightmaps(target, java.util.EnumSet.allOf(Heightmap.Type.class));
            }
            var previous = deferred.getHeightmap(Heightmap.Type.WORLD_SURFACE_WG).asLongArray().clone();
            boolean rebuilds = VerticalTerrainGeneration.rebuildsHeightmaps(context, deferred);
            assertEquals(scenario != 3, rebuilds, "the same native-band/extension/void predicate governs deferral and final application");
            int dy = scenario == 3 ? 512 : 0;
            var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
            GenerationChunkProjection.apply(dy, band.getBottomY(), band.getTopY(), biomes, structures, source, complete, null);
            GenerationChunkProjection.apply(dy, band.getBottomY(), band.getTopY(), biomes, structures, source, deferred, null, !rebuilds);
            if (rebuilds) assertArrayEquals(previous, deferred.getHeightmap(Heightmap.Type.WORLD_SURFACE_WG).asLongArray(), "the explicit pipeline avoids its intermediate rebuild");
            else assertFalse(java.util.Arrays.equals(previous, deferred.getHeightmap(Heightmap.Type.WORLD_SURFACE_WG).asLongArray()), "the End-void early return must retain projection's complete fallback");
            var sampler = generator.noise(generator.context(dev.kyoki.unbound.frame.FrameState.zero(space))).getMultiNoiseSampler();
            VerticalTerrainGeneration.apply(context, complete, biomes, sampler);
            VerticalTerrainGeneration.apply(context, deferred, biomes, sampler);
            var oracle = chunk(biomes, -32, 128);
            var sections = GenerationChunkSnapshot.copySections(deferred.getSectionArray());
            System.arraycopy(sections, 0, oracle.getSectionArray(), 0, sections.length);
            Heightmap.populateHeightmaps(oracle, java.util.EnumSet.allOf(Heightmap.Type.class));
            for (Heightmap.Type type : Heightmap.Type.values()) {
                assertArrayEquals(oracle.getHeightmap(type).asLongArray(), deferred.getHeightmap(type).asLongArray(), scenario + " final native " + type);
                assertArrayEquals(complete.getHeightmap(type).asLongArray(), deferred.getHeightmap(type).asLongArray(), scenario + " complete/deferred " + type);
            }
        }
    }

    @Test void nativeNetherAndEndBandsProjectAllStateIntoTheTallWindow() {
        var biomes = biomes();
        for (String dimension : new String[]{"nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            var band = generator.generationBand();
            var source = chunk(biomes, band.getBottomY(), band.getHeight());
            var target = chunk(biomes, -2032, 4064);
            BlockPos first = new BlockPos(1, 0, 1), last = new BlockPos(2, 255, 2), work = new BlockPos(3, 200, 3);
            source.setBlockState(first, Blocks.NETHERRACK.getDefaultState(), false);
            source.setBlockState(last, Blocks.END_STONE.getDefaultState(), false);
            source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, work, 0, 1));
            source.markBlockForPostProcessing(work);
            var chest = new NbtCompound(); chest.putString("id", "minecraft:chest");
            chest.putInt("x", 4); chest.putInt("y", 202); chest.putInt("z", 5); source.addPendingBlockEntityNbt(chest);
            source.addEntity(entity(203.5)); source.setStatus(ChunkStatus.FEATURES);
            GenerationChunkProjection.apply(0, band.getBottomY(), band.getTopY(), biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null), source, target, null);
            assertTrue(target.getBlockState(first).isOf(Blocks.NETHERRACK));
            assertTrue(target.getBlockState(last).isOf(Blocks.END_STONE));
            assertTrue(target.getBlockState(first.down()).isAir());
            assertTrue(target.getBlockState(last.up()).isAir());
            assertEquals(1, target.getEntities().size());
            assertEquals(203.5, target.getEntities().get(0).getList("Pos", 6).getDouble(1));
            assertEquals(202, target.getPackedBlockEntityNbt(new BlockPos(4, 202, 5)).getInt("y"));
            assertTrue(target.getBlockTickScheduler().isQueued(work, Blocks.STONE));
            assertEquals(1, java.util.Arrays.stream(target.getPostProcessingLists()).filter(java.util.Objects::nonNull).mapToInt(List::size).sum());
            assertTrue(source.getBlockState(last).isOf(Blocks.END_STONE), "source palettes and records stay immutable");
        }
    }

    @Test void snapshotProjectionOwnsItsPalettesAndRecordsAcrossRecipients() {
        var biomes = biomes();
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var source = chunk(biomes, 0, 32);
        var block = new BlockPos(2, 18, 3);
        source.setBlockState(block, Blocks.GOLD_BLOCK.getDefaultState(), false);
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.GOLD_BLOCK, block, 0, 1));
        source.markBlockForPostProcessing(block);
        source.addEntity(entity(19.5));
        source.setStatus(ChunkStatus.FEATURES);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, structures);
        var first = chunk(biomes, -16, 48);
        var second = chunk(biomes, -16, 48);
        snapshot.project(-16, 0, 32, first, null, true);
        snapshot.project(-16, 0, 32, second, null, true);
        var projected = block.down(16);
        first.setBlockState(projected, Blocks.DIRT.getDefaultState(), false);
        first.getEntities().get(0).putBoolean("recipient-only", true);
        assertTrue(second.getBlockState(projected).isOf(Blocks.GOLD_BLOCK));
        assertFalse(second.getEntities().get(0).contains("recipient-only"));
        assertTrue(second.getBlockTickScheduler().isQueued(projected, Blocks.GOLD_BLOCK));
        assertEquals(3.5, second.getEntities().get(0).getList("Pos", 6).getDouble(1));
        assertTrue(snapshot.instantiate().getBlockState(block).isOf(Blocks.GOLD_BLOCK));
    }

    @Test void shorterSettingsBandStillRequiresItsCompleteSourceBeforeMutation() {
        var biomes = biomes();
        var incomplete = chunk(biomes, 0, 112); incomplete.setStatus(ChunkStatus.FEATURES);
        var target = chunk(biomes, -2032, 4064);
        var untouched = new BlockPos(1, 150, 1);
        target.setBlockState(untouched, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkProjection.apply(0, 0, 128, biomes,
                new StructureContext(null, DynamicRegistryManager.EMPTY, null), incomplete, target, null));
        assertTrue(target.getBlockState(untouched).isOf(Blocks.DIAMOND_BLOCK));
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        for (var key : List.of(BiomeKeys.PLAINS, BiomeKeys.THE_VOID, BiomeKeys.DESERT))
            Registry.register(registry, key, lookup.getOrThrow(key).value());
        return registry;
    }

    private static ProtoChunk chunk(Registry<Biome> biomes, int bottom, int height) {
        return new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA,
                HeightLimitView.create(bottom, height), biomes, null);
    }

    private static NbtCompound entity(double y) {
        var nbt = new NbtCompound(); nbt.putString("id", "minecraft:armor_stand");
        var pos = new NbtList(); pos.add(NbtDouble.of(2.5)); pos.add(NbtDouble.of(y)); pos.add(NbtDouble.of(3.5));
        nbt.put("Pos", pos); return nbt;
    }

    @Test void upperPhysicalBoundaryClipsGeneratedStateAndKeepsIndependentPalettesAndQueues() {
        var biomes = biomes(); var source = chunk(biomes, -64, 384); var target = chunk(biomes, -2032, 4064);
        var retained = new BlockPos(2, -60, 3); var clipped = new BlockPos(2, -16, 3);
        source.setBlockState(retained, Blocks.BELL.getDefaultState(), false);
        source.setBlockState(clipped, Blocks.STONE.getDefaultState(), false);
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.BELL, retained, 0, 1));
        source.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, clipped, 0, 2));
        source.markBlockForPostProcessing(retained); source.markBlockForPostProcessing(clipped);
        var chest = new NbtCompound(); chest.putString("id", "minecraft:chest");
        chest.putInt("x", 4); chest.putInt("y", -50); chest.putInt("z", 5); source.addPendingBlockEntityNbt(chest);
        source.addEntity(entity(-30.5)); source.addEntity(entity(0)); source.setStatus(ChunkStatus.FEATURES);
        target.setBlockState(new BlockPos(1, 1900, 1), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        target.markBlockForPostProcessing(new BlockPos(1, 1900, 1));
        var poi = new ArrayList<BlockPos>();
        GenerationChunkProjection.apply(2048, -64, 320, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null), source, target,
                (pos, oldState, newState) -> poi.add(pos.toImmutable()));
        var projected = retained.up(2048);
        assertTrue(target.getBlockState(projected).isOf(Blocks.BELL));
        assertTrue(target.getBlockState(new BlockPos(1, 1900, 1)).isAir());
        assertEquals(BiomeKeys.THE_VOID, target.getSection(target.getSectionIndex(1900)).getBiome(0, 0, 0).getKey().orElseThrow());
        assertEquals(1, target.getBlockTickScheduler().getTickCount());
        assertTrue(target.getBlockTickScheduler().isQueued(projected, Blocks.BELL));
        assertEquals(1, target.getEntities().size());
        assertEquals(2017.5, target.getEntities().get(0).getList("Pos", 6).getDouble(1));
        assertEquals(1998, target.getPackedBlockEntityNbt(new BlockPos(4, 1998, 5)).getInt("y"));
        assertEquals(List.of(projected), poi);
        assertEquals(1988, target.sampleHeightmap(Heightmap.Type.WORLD_SURFACE_WG, 2, 3));
        assertEquals(1, java.util.Arrays.stream(target.getPostProcessingLists()).filter(java.util.Objects::nonNull).mapToInt(List::size).sum());
        target.setBlockState(projected, Blocks.GOLD_BLOCK.getDefaultState(), false);
        target.getEntities().get(0).putString("changed", "target");
        target.getPackedBlockEntityNbt(new BlockPos(4, 1998, 5)).putString("changed", "target");
        assertTrue(source.getBlockState(retained).isOf(Blocks.BELL));
        assertEquals(-30.5, source.getEntities().get(0).getList("Pos", 6).getDouble(1));
        assertFalse(chest.contains("changed"));
        assertEquals(2, source.getBlockTickScheduler().getTickCount());
    }

    @Test void lowerPhysicalBoundaryIncludesFirstCellAndClonesShiftedStructurePiecesAndReferences() {
        var biomes = biomes(); var source = chunk(biomes, -64, 384); var target = chunk(biomes, -2032, 4064);
        source.setBlockState(new BlockPos(1, 15, 1), Blocks.STONE.getDefaultState(), false);
        source.setBlockState(new BlockPos(1, 16, 1), Blocks.GOLD_BLOCK.getDefaultState(), false);
        source.setBlockState(new BlockPos(2, 319, 2), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var structure = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var piece = new DesertTempleGenerator(Random.create(1), 0, 0);
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
        source.addStructureReference(structure, new ChunkPos(2, 3).toLong()); source.setStatus(ChunkStatus.FEATURES);
        GenerationChunkProjection.apply(-2048, -64, 320, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null), source, target, null);
        assertTrue(target.getBlockState(new BlockPos(1, -2032, 1)).isOf(Blocks.GOLD_BLOCK));
        assertTrue(target.getBlockState(new BlockPos(2, -1729, 2)).isOf(Blocks.DIAMOND_BLOCK));
        assertEquals(piece.getBoundingBox().getMinY() - 2048, target.getStructureStart(structure).getBoundingBox().getMinY());
        target.getStructureStart(structure).getChildren().get(0).translate(0, 7, 0);
        target.getStructureReferences(structure).clear();
        assertEquals(1, source.getStructureReferences(structure).size());
        assertNotEquals(piece.getBoundingBox().getMinY() - 2048, target.getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinY());
    }

    @Test void projectionRejectsPreexistingPersistentStateBeforeReplacingAnySection() {
        var biomes = biomes(); var source = chunk(biomes, -64, 384); source.setStatus(ChunkStatus.FEATURES);
        for (int kind = 0; kind < 3; kind++) {
            var target = chunk(biomes, -2032, 4064); var pos = new BlockPos(1, 70, 1);
            target.setBlockState(pos, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            if (kind == 0) target.addEntity(entity(70));
            else if (kind == 1) target.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.STONE, pos, 0, 0));
            else { var nbt = new NbtCompound(); nbt.putString("id", "DUMMY"); nbt.putInt("x", 1); nbt.putInt("y", 70); nbt.putInt("z", 1); target.addPendingBlockEntityNbt(nbt); }
            assertThrows(IllegalStateException.class, () -> GenerationChunkProjection.apply(0, -64, 320, biomes,
                    new StructureContext(null, DynamicRegistryManager.EMPTY, null), source, target, null));
            assertTrue(target.getBlockState(pos).isOf(Blocks.DIAMOND_BLOCK));
        }
    }

    @Test void completedProjectionKeepsAReferenceIncrementedAtNativeStarts() {
        var biomes = biomes(); var source = chunk(biomes, -64, 384); var target = chunk(biomes, -2032, 4064);
        var registries = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var structure = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var original = new DesertTempleGenerator(Random.create(8), 0, 0);
        var completed = original.toNbt(registries); completed.putInt("HPos", 73); completed.putBoolean("hasPlacedChest0", true);
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 0,
                new StructurePiecesList(List.of(new DesertTempleGenerator(completed)))));
        var published = new StructureStart(structure, target.getPos(), 0, new StructurePiecesList(List.of(original)));
        published.incrementReferences(); target.setStructureStart(structure, published);
        source.setStatus(ChunkStatus.FEATURES); target.setStatus(ChunkStatus.STRUCTURE_STARTS);
        GenerationChunkProjection.apply(-2048, -64, 320, biomes, registries, source, target, null);
        var result = target.getStructureStart(structure);
        assertEquals(1, result.getReferences());
        assertEquals(GenerationNbtProjection.structurePiece(completed, -2048), result.getChildren().get(0).toNbt(registries));
        assertEquals(0, source.getStructureStart(structure).getReferences());
    }
}
