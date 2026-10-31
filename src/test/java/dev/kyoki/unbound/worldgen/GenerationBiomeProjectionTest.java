package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class GenerationBiomeProjectionTest {
    @Test void immutableBiomeProjectionReadsNoBlocksAndKeepsMutablePaletteOwnersSeparate() {
        var biomes = biomes(); var values = biomes.streamEntries().limit(12).toList();
        var height = HeightLimitView.create(-64, 384);
        var sections = new CountingSection[height.countVerticalSections()];
        for (int i = 0; i < sections.length; i++) sections[i] = new CountingSection(biomes);
        var source = new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, sections,
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), height, biomes, null);
        var climateQueries = new AtomicInteger();
        source.populateBiomes((x, y, z, ignored) -> { climateQueries.incrementAndGet(); return values.get(Math.floorMod(x + 3 * y + 7 * z, 2)); }, null);
        source.setStatus(ChunkStatus.BIOMES);
        var snapshot = new GenerationRawSource.BiomeSnapshot(source);
        var first = chunk(biomes, -64, 384); var second = chunk(biomes, -64, 384);
        var marker = first.getPos().getBlockPos(3, 70, 4);
        first.setBlockState(marker, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var blocks = Arrays.stream(first.getSectionArray()).map(ChunkSection::getBlockStateContainer).toList();
        snapshot.projectTo(first, 0, biomes); snapshot.projectTo(second, 0, biomes);
        for (int i = 0; i < blocks.size(); i++) assertSame(blocks.get(i), first.getSection(i).getBlockStateContainer(), "biome work must not clone block palettes");
        assertTrue(first.getBlockState(marker).isOf(Blocks.DIAMOND_BLOCK));
        for (var section : sections) assertEquals(0, section.visits, "capture and projection never visit block voxels");
        var expected = second.getSection(second.getSectionIndex(70)).getBiome(0, 0, 0);
        for (int i = 0; i < values.size(); i++) {
            int x = i % 4, z = i / 4;
            assertDoesNotThrow(() -> mutable(first).swapUnsafe(x, 2, z, values.get(x + 4 * z)));
            mutable(source).swapUnsafe(x, 2, z, values.get((i + 1) % values.size()));
        }
        assertEquals(expected, second.getSection(second.getSectionIndex(70)).getBiome(0, 0, 0));
        var third = chunk(biomes, -64, 384); snapshot.projectTo(third, 0, biomes);
        assertEquals(24 * 64, climateQueries.get(), "all three projections reuse the one completed native biome field");
        for (int section = 0; section < third.getSectionArray().length; section++)
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                assertEquals(second.getSection(section).getBiome(x, y, z), third.getSection(section).getBiome(x, y, z));
    }

    @Test void negativePageMapsEveryNativeBiomeAndFillsEveryOtherSectionWithCompactVoid() {
        var biomes = biomes(); var values = biomes.streamEntries().limit(12).toList();
        var source = chunk(biomes, -64, 384);
        source.populateBiomes((x, y, z, ignored) -> values.get(Math.floorMod(x + 3 * y + 7 * z, values.size())), null);
        source.setStatus(ChunkStatus.BIOMES);
        var target = chunk(biomes, -768, 1536);
        new GenerationRawSource.BiomeSnapshot(source).projectTo(target, 256, biomes);
        for (int section = 0; section < target.getSectionArray().length; section++) {
            int sourceY = target.sectionIndexToCoord(section) * 16 - 256;
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
                var expected = sourceY >= -64 && sourceY < 320 ? source.getSection(source.getSectionIndex(sourceY)).getBiome(x, y, z)
                        : biomes.entryOf(BiomeKeys.THE_VOID);
                assertEquals(expected, target.getSection(section).getBiome(x, y, z));
            }
        }
        assertTrue(Arrays.stream(target.getSectionArray()).allMatch(ChunkSection::isEmpty));
    }

    @Test void completeBiomeStageMatchesFinalTerrainPassAcrossProfilesAndExactPagesWithoutBlockVisits() {
        var biomes = biomes(); var values = biomes.streamEntries().limit(12).toList();
        for (String dimension : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = generator(dimension);
            var origin = FrameState.zero(new SpaceId(generator.logicalDimension().toString())).origin();
            var nativeContext = generator.context(new FrameState(origin, BigInteger.ZERO));
            var sampler = generator.noise(nativeContext).getMultiNoiseSampler();
            var band = generator.generationBand();
            var source = chunk(biomes, band.getBottomY(), band.getHeight());
            source.populateBiomes((x, y, z, ignored) -> values.get(Math.floorMod(x + 3 * y + 7 * z, values.size())), sampler);
            source.setStatus(ChunkStatus.BIOMES);
            var snapshot = new GenerationRawSource.BiomeSnapshot(source);
            for (FrameState frame : new FrameState[]{new FrameState(origin, BigInteger.ZERO), new FrameState(origin, BigInteger.ZERO, -1),
                    new FrameState(origin, BigInteger.TEN.pow(100).negate()), new FrameState(origin, BigInteger.TEN.pow(100))}) {
                var context = generator.context(frame);
                var view = HeightLimitView.create(-768, 1536);
                var sections = new CountingSection[view.countVerticalSections()];
                for (int i = 0; i < sections.length; i++) sections[i] = new CountingSection(biomes);
                var actual = new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, sections,
                        new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), view, biomes, null);
                var expected = chunk(biomes, view.getBottomY(), view.getHeight());
                if (generator.nativeStratum().physicalBand(frame.verticalOrigin(), view.getBottomY(), view.getTopY()).isPresent()) {
                    snapshot.projectTo(actual, -context.yOffset(), biomes);
                    snapshot.projectTo(expected, -context.yOffset(), biomes);
                } else {
                    GenerationRawSource.BiomeSnapshot.fillVoid(actual, biomes);
                    GenerationRawSource.BiomeSnapshot.fillVoid(expected, biomes);
                }
                for (int i = 0; i < sections.length; i++)
                    actual.getSectionArray()[i] = sections[i] = new CountingSection(actual.getSection(i));
                VerticalTerrainGeneration.populateBiomes(context, actual, biomes, sampler);
                VerticalTerrainGeneration.apply(context, expected, biomes, sampler);
                for (int section = 0; section < actual.getSectionArray().length; section++) {
                    assertTrue(actual.getSection(section).isEmpty(), "BIOMES must not construct block terrain");
                    for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                        assertEquals(expected.getSection(section).getBiome(x, y, z), actual.getSection(section).getBiome(x, y, z), dimension + " " + frame);
                }
                for (var section : sections) assertEquals(0, section.visits, "finished BIOMES performs no block voxel reads");
            }
        }
    }

    private static LogicalChunkGenerator generator(String dimension) {
        if (!dimension.equals("amplified")) return DimensionGenerationProfileTest.generator(dimension);
        var lookup = WorldgenSampling.registries();
        var source = DimensionGenerationProfileTest.generator("overworld");
        var result = new LogicalChunkGenerator(source.getBiomeSource(),
                lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.AMPLIFIED),
                source.logicalDimension());
        result.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        return result;
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }

    private static ProtoChunk chunk(Registry<Biome> biomes, int bottom, int height) {
        return new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(bottom, height), biomes, null);
    }

    @SuppressWarnings("unchecked")
    private static PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>> mutable(ProtoChunk chunk) {
        return (PalettedContainer<net.minecraft.registry.entry.RegistryEntry<Biome>>)chunk.getSection(chunk.getSectionIndex(70)).getBiomeContainer();
    }

    private static final class CountingSection extends ChunkSection {
        int visits;
        CountingSection(Registry<Biome> biomes) { super(biomes); }
        CountingSection(ChunkSection source) { super(source.getBlockStateContainer(), source.getBiomeContainer()); }
        @Override public BlockState getBlockState(int x, int y, int z) { visits++; return super.getBlockState(x, y, z); }
    }
}
