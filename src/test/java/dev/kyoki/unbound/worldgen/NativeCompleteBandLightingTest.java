package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import org.junit.jupiter.api.Test;

class NativeCompleteBandLightingTest {
    @Test void completeNormalBandsUseNativeLightAcrossSignedPagesAndSymbolicHorizontalFrames() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var space = new SpaceId(generator.logicalDimension().toString());
        var huge = ExactInteger.parse("2^(10^100)");
        for (var origin : new SimulationOrigin[]{SimulationOrigin.zero(space), new SimulationOrigin(space, huge, huge.negate())})
            for (int page : new int[]{-1, 0, 1}) {
                var context = generator.context(new FrameState(origin, BigInteger.ZERO, page));
                var target = chunk(context, HeightLimitView.create(-768, 1536), false);
                assertTrue(CanonicalLighting.nativeCompleteBand(context, target));
                assertFalse(CanonicalLighting.needsSourceLight(context, target));
                assertFalse(target.isLightOn(), "admission never publishes LIGHT or mutates the chunk");
                assertEquals(ChunkStatus.FEATURES, target.getStatus());
            }
    }

    @Test void haloAndActualFloorAreRequiredRatherThanUnusedPaletteEntries() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        assertFalse(CanonicalLighting.nativeCompleteBand(context, chunk(context, HeightLimitView.create(-64, 384), false)));
        assertFalse(CanonicalLighting.nativeCompleteBand(context, chunk(context, HeightLimitView.create(-80, 400), false)));
        var exact = chunk(context, HeightLimitView.create(-80, 416), false);
        assertTrue(CanonicalLighting.nativeCompleteBand(context, exact));
        var floor = exact.getSection(exact.getSectionIndex(-64));
        floor.setBlockState(7, 0, 9, Blocks.GLASS.getDefaultState(), false);
        assertFalse(CanonicalLighting.nativeCompleteBand(context, exact), "one real opening keeps authoritative private lighting");
        floor.setBlockState(7, 0, 9, Blocks.DEEPSLATE.getDefaultState(), false);
        assertTrue(CanonicalLighting.nativeCompleteBand(context, exact), "unused AIR/GLASS palette entries do not disqualify a real sealed floor");
    }

    @Test void loadedLitCustomAndIncompleteRecipientsStayOnTheOriginalRoute() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var view = HeightLimitView.create(-768, 1536);
        var target = chunk(context, view, false);
        target.setStatus(ChunkStatus.CARVERS);
        assertFalse(CanonicalLighting.nativeCompleteBand(context, target));
        target.setStatus(ChunkStatus.FULL);
        assertFalse(CanonicalLighting.nativeCompleteBand(context, target));
        target.setStatus(ChunkStatus.INITIALIZE_LIGHT); target.setLightOn(true);
        assertFalse(CanonicalLighting.nativeCompleteBand(context, target));
        assertFalse(CanonicalLighting.nativeCompleteBand(context, chunk(context, view, true)));
        target.setLightOn(false);
        var distant = generator.context(new FrameState(context.frame().origin(), BigInteger.TEN.pow(100)));
        assertFalse(CanonicalLighting.nativeCompleteBand(distant, target));
    }

    @Test void otherProfilesRetainTheirExistingSourceAndBoundaryPolicy() {
        var normal = DimensionGenerationProfileTest.generator("overworld");
        var normalContext = normal.context(FrameState.zero(new SpaceId(normal.logicalDimension().toString())));
        var target = chunk(normalContext, HeightLimitView.create(-768, 1536), false);
        for (String dimension : new String[]{"nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
            assertFalse(CanonicalLighting.nativeCompleteBand(context, target));
        }
        var amplified = new LogicalChunkGenerator(normal.getBiomeSource(), WorldgenSampling.registries()
                .getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.AMPLIFIED), normal.logicalDimension());
        amplified.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), normal.worldSeed());
        assertFalse(CanonicalLighting.nativeCompleteBand(amplified.context(normalContext.frame()), target));
    }

    private static ProtoChunk chunk(GenerationContext context, HeightLimitView view, boolean custom) {
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var pos = new ChunkPos(-2, 3);
        var chunk = custom ? new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, view, biomes, null) { }
                : new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, view, biomes, null);
        int y = -64 - context.yOffset();
        if (!chunk.isOutOfHeightLimit(y)) {
            var floor = chunk.getSection(chunk.getSectionIndex(y));
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                floor.setBlockState(x, y & 15, z, Blocks.DEEPSLATE.getDefaultState(), false);
        }
        chunk.setStatus(ChunkStatus.FEATURES);
        return chunk;
    }
}
