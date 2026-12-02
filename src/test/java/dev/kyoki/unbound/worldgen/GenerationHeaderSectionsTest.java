package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeCoords;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class GenerationHeaderSectionsTest {
    @Test void nativeConstructorKeepsFullHeightAndPrivateArraysWithoutPerHeaderSectionConstruction() {
        var sampling = new WorldgenSampling(71);
        var biomes = biomes(sampling);
        var template = new GenerationHeaderSections(WorldgenSampling.HEIGHT, biomes);
        var original = new ProtoChunk(new ChunkPos(3, -5), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
        original.setStatus(ChunkStatus.STRUCTURE_STARTS);
        var starts = new GenerationRawSource.Starts(original, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        var first = starts.instantiateHeader(template);
        var leaf = first.getSection(0);
        assertEquals(original.getBottomY(), first.getBottomY());
        assertEquals(original.getHeight(), first.getHeight());
        assertEquals(original.getTopY(), first.getTopY());
        assertSame(ChunkStatus.STRUCTURE_STARTS, first.getStatus());
        assertEquals(24, first.getSectionArray().length);
        for (int n = 0; n < 289; n++) {
            var neighbor = starts.instantiateHeader(template);
            assertNotSame(first, neighbor);
            assertNotSame(first.getSectionArray(), neighbor.getSectionArray());
            assertNotSame(first.getPostProcessingLists(), neighbor.getPostProcessingLists());
            assertNotSame(first.getBlockTickScheduler(), neighbor.getBlockTickScheduler());
            for (int i = 0; i < neighbor.getSectionArray().length; i++) {
                assertSame(leaf, neighbor.getSection(i), "every header reuses the same immutable empty leaf");
                assertEquals(original.getSection(i).getBiome(3, 2, 1), neighbor.getSection(i).getBiome(3, 2, 1));
                assertEquals(original.getSection(i).isEmpty(), neighbor.getSection(i).isEmpty());
            }
        }
        for (int y : new int[]{original.getBottomY() - 1, original.getBottomY(), original.getTopY() - 1, original.getTopY()}) {
            var pos = new BlockPos(49, y, -79);
            assertEquals(original.getBlockState(pos), first.getBlockState(pos));
            assertEquals(original.getFluidState(pos), first.getFluidState(pos));
        }
        first.getSectionArray()[0] = new ChunkSection(biomes);
        assertSame(leaf, starts.instantiateHeader(template).getSection(0), "native constructor must copy the template array");
        assertThrows(IllegalArgumentException.class, () -> template.instantiate(original.getPos(), HeightLimitView.create(-64, 256), biomes));
    }

    @Test void sectionMutationAndPaletteEscapeCannotChangeAnotherHeader() {
        var sampling = new WorldgenSampling(71);
        var biomes = biomes(sampling);
        var template = new GenerationHeaderSections(WorldgenSampling.HEIGHT, biomes);
        var first = template.instantiate(new ChunkPos(3, -5), WorldgenSampling.HEIGHT, biomes);
        var second = template.instantiate(new ChunkPos(4, -5), WorldgenSampling.HEIGHT, biomes);
        var section = first.getSection(0);
        assertSame(section, second.getSection(0));
        assertThrows(UnsupportedOperationException.class, () -> section.setBlockState(0, 0, 0, Blocks.STONE.getDefaultState()));
        assertThrows(UnsupportedOperationException.class, () -> section.setBlockState(0, 0, 0, Blocks.STONE.getDefaultState(), false));
        assertThrows(UnsupportedOperationException.class, section::lock);
        assertThrows(UnsupportedOperationException.class, section::unlock);
        assertThrows(UnsupportedOperationException.class, section::calculateCounts);
        assertThrows(UnsupportedOperationException.class, () -> section.readDataPacket(null));
        assertThrows(UnsupportedOperationException.class, () -> section.readBiomePacket(null));
        assertThrows(UnsupportedOperationException.class, () -> section.populateBiomes(null, null, 0, 0, 0));
        var blocks = section.getBlockStateContainer();
        blocks.swapUnsafe(0, 0, 0, Blocks.STONE.getDefaultState());
        assertNotSame(blocks, section.getBlockStateContainer());
        var palette = section.getBiomeContainer().slice();
        palette.swapUnsafe(0, 0, 0, biomes.entryOf(BiomeKeys.THE_VOID));
        assertNotSame(palette, section.getBiomeContainer());
        assertTrue(second.getSection(0).getBlockState(0, 0, 0).isAir());
        assertEquals(biomes.entryOf(BiomeKeys.PLAINS), second.getSection(0).getBiome(0, 0, 0));
        assertTrue(section.isEmpty());
        assertFalse(section.hasRandomTicks());
        assertThrows(UnsupportedOperationException.class, () -> first.setBlockState(new BlockPos(48, -64, -80), Blocks.STONE.getDefaultState(), false));
    }

    @Test void nativeMonumentRoomsAndCarverMemoRemainPrivateAndMutableOwnersRemainWritable() throws Exception {
        var sampling = new WorldgenSampling(0x4d4f4e554d454e54L);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.TEN.pow(12), BigInteger.TEN.pow(12).negate()));
        var biomes = biomes(sampling);
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var original = new ProtoChunk(new ChunkPos(7, -11), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
        original.setStatus(ChunkStatus.STRUCTURE_STARTS);
        var structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        var base = GenerationMonumentCloneTest.nativeBase(context, original.getPos());
        original.setStructureStart(structure, new StructureStart(structure, original.getPos(), 2, new StructurePiecesList(List.of(base))));
        var expectedRooms = GenerationMonumentCloneTest.rooms(base, structures);
        var expectedSettings = context.call(() -> sampling.logical.getGenerationSettings(sampling.biomes.getBiome(
                BiomeCoords.fromBlock(original.getPos().getStartX()), 0, BiomeCoords.fromBlock(original.getPos().getStartZ()),
                sampling.logical.noise(context).getMultiNoiseSampler())));
        original.getOrCreateGenerationSettings(() -> expectedSettings);
        var starts = context.call(() -> new GenerationRawSource.Starts(original, biomes, structures));
        var template = new GenerationHeaderSections(WorldgenSampling.HEIGHT, biomes);
        var first = starts.instantiateHeader(template);
        var second = starts.instantiateHeader(template);
        var mutable = starts.instantiate();
        var fallbackCalls = new AtomicInteger();
        for (var chunk : List.of(first, second, mutable)) {
            assertEquals(expectedRooms, GenerationMonumentCloneTest.rooms(GenerationMonumentCloneTest.base(chunk, structure), structures));
            assertSame(expectedSettings, chunk.getOrCreateGenerationSettings(() -> { fallbackCalls.incrementAndGet(); return expectedSettings; }));
        }
        assertEquals(0, fallbackCalls.get());
        assertNotSame(first.getStructureStart(structure), second.getStructureStart(structure));
        GenerationMonumentCloneTest.children(GenerationMonumentCloneTest.base(first, structure)).get(0).translate(100, 32, -70);
        first.getStructureStart(structure).incrementReferences();
        assertEquals(expectedRooms, GenerationMonumentCloneTest.rooms(GenerationMonumentCloneTest.base(second, structure), structures));
        assertEquals(expectedRooms, GenerationMonumentCloneTest.rooms(GenerationMonumentCloneTest.base(mutable, structure), structures));
        assertEquals(expectedRooms, GenerationMonumentCloneTest.rooms(base, structures));
        assertEquals(2, second.getStructureStart(structure).getReferences());
        var box = second.getStructureStart(structure).getBoundingBox();
        int matching = 0, missing = 0;
        for (int x = original.getPos().x - 8; x <= original.getPos().x + 8; x++) {
            for (int z = original.getPos().z - 8; z <= original.getPos().z + 8; z++) {
                var targetPos = new ChunkPos(x, z);
                var target = template.instantiate(targetPos, WorldgenSampling.HEIGHT, biomes);
                boolean expected = box.intersectsXZ(targetPos.getStartX(), targetPos.getStartZ(), targetPos.getEndX(), targetPos.getEndZ());
                starts.addReferencesTo(target);
                assertEquals(expected ? 1 : 0, target.getStructureReferences(structure).size(), targetPos.toString());
                if (expected) {
                    matching++;
                    assertTrue(target.getStructureReferences(structure).contains(original.getPos().toLong()));
                    target.getStructureReferences(structure).clear();
                    starts.addReferencesTo(target);
                    assertTrue(target.getStructureReferences(structure).contains(original.getPos().toLong()));
                } else missing++;
            }
        }
        assertTrue(matching > 1 && missing > 0, "a native monument straddles adjacent columns and excludes nonintersecting columns");
        var pos = mutable.getPos().getBlockPos(1, 70, 1);
        mutable.setBlockState(pos, Blocks.GOLD_BLOCK.getDefaultState(), false);
        assertTrue(mutable.getBlockState(pos).isOf(Blocks.GOLD_BLOCK));
        assertTrue(second.getBlockState(pos).isAir());
    }

    private static Registry<Biome> biomes(WorldgenSampling sampling) {
        Registry<Biome> result = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        for (var key : List.of(BiomeKeys.PLAINS, BiomeKeys.THE_VOID)) Registry.register(result, key,
                sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(key).value());
        return result;
    }
}
