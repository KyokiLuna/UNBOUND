package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class GenerationRawSourceTest {
    @Test void cachedStructureHeadersReturnIndependentRealPiecesAndNoTerrain() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        ProtoChunk source = new ProtoChunk(new ChunkPos(3, -5), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
        source.setStatus(ChunkStatus.STRUCTURE_STARTS);
        var structure = lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var piece = new DesertTempleGenerator.Piece(Random.create(1), source.getPos().getStartX(), source.getPos().getStartZ());
        int originalX = piece.getBoundingBox().getMinX();
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
        var pos = source.getPos().getBlockPos(1, 70, 1);
        source.setBlockState(pos, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var headers = new GenerationRawSource.Starts(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        piece.translate(1000, 0, 0);
        ProtoChunk first = headers.instantiate(), second = headers.instantiate();
        first.getStructureStart(structure).getChildren().get(0).translate(100, 0, 0);
        first.getStructureStart(structure).incrementReferences();
        first.setBlockState(pos, Blocks.GOLD_BLOCK.getDefaultState(), false);
        assertSame(ChunkStatus.STRUCTURE_STARTS, second.getStatus());
        assertEquals(originalX, second.getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinX());
        assertEquals(2, second.getStructureStart(structure).getReferences());
        assertTrue(second.getBlockState(pos).isAir(), "structure-only access cannot import a mutable neighbor's terrain");
        assertTrue(source.getBlockState(pos).isOf(Blocks.DIAMOND_BLOCK));
    }

    @Test void isolatedNestedNoiseWorkRunsInlineAndRestoresTheScopeAfterExceptions() {
        Thread caller = Thread.currentThread();
        assertFalse(GenerationRawSource.active());
        var failure = new IllegalStateException("intentional isolated-stage failure");
        GenerationRawSource.isolated(() -> {
            assertTrue(GenerationRawSource.active());
            assertSame(caller, CompletableFuture.supplyAsync(Thread::currentThread, GenerationRawSource.directExecutor()).join());
            assertSame(failure, assertThrows(IllegalStateException.class, () -> GenerationRawSource.isolated(() -> {
                GenerationRawSource.directExecutor().execute(() -> { throw failure; });
                return null;
            })));
            assertTrue(GenerationRawSource.active(), "the outer generation scope must survive a nested failure");
            return null;
        });
        assertFalse(GenerationRawSource.active());
    }
}
