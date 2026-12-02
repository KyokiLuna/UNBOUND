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
    @Test void completeKnownBandsUseNativeLightAcrossSignedPagesAndSymbolicHorizontalFrames() {
        var huge = ExactInteger.parse("2^(10^100)");
        for (String profile : new String[]{"overworld", "large_biomes", "amplified", "nether", "end"}) {
            var generator = generator(profile);
            var space = new SpaceId(generator.logicalDimension().toString());
            for (var origin : new SimulationOrigin[]{SimulationOrigin.zero(space), new SimulationOrigin(space, huge, huge.negate())})
                for (int page : new int[]{-1, 0, 1}) {
                    var context = generator.context(new FrameState(origin, BigInteger.ZERO, page));
                    var target = chunk(context, HeightLimitView.create(-768, 1536), false);
                    boolean nativeSolve = !profile.equals("nether");
                    assertEquals(nativeSolve, CanonicalLighting.nativeCompleteBand(context, target), profile);
                    assertEquals(!nativeSolve, CanonicalLighting.needsSourceLight(context, target), profile);
                    assertFalse(target.isLightOn(), "admission never publishes LIGHT or mutates the chunk");
                    assertEquals(ChunkStatus.FEATURES, target.getStatus());
                }
        }
    }

    @Test void bothHalosAreRequiredButTheNativeSolveDoesNotRequireASealedFloor() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        assertFalse(CanonicalLighting.nativeCompleteBand(context, chunk(context, HeightLimitView.create(-64, 384), false)));
        assertFalse(CanonicalLighting.nativeCompleteBand(context, chunk(context, HeightLimitView.create(-80, 400), false)));
        var exact = chunk(context, HeightLimitView.create(-80, 416), false);
        assertTrue(CanonicalLighting.nativeCompleteBand(context, exact));
        var floor = exact.getSection(exact.getSectionIndex(-64));
        floor.setBlockState(7, 0, 9, Blocks.GLASS.getDefaultState(), false);
        assertTrue(CanonicalLighting.nativeCompleteBand(context, exact), "native LIGHT solves actual geometry through the real opening without imports");
        floor.setBlockState(7, 0, 9, Blocks.DEEPSLATE.getDefaultState(), false);
        assertTrue(CanonicalLighting.nativeCompleteBand(context, exact), "admission depends on full geometry bounds, not palette history");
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

    @Test void unknownSettingsShapesAndUnsupportedLightEnginesRetainTheOriginalRoute() {
        var generator = generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var target = chunk(context, HeightLimitView.create(-768, 1536), false);
        var lookup = WorldgenSampling.registries();
        var unknown = new LogicalChunkGenerator(generator.getBiomeSource(), net.minecraft.registry.entry.RegistryEntry.of(generator.settings().value()), generator.logicalDimension());
        unknown.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), generator.worldSeed());
        assertFalse(CanonicalLighting.nativeCompleteBand(unknown.context(context.frame()), target), "unregistered/custom settings do not inherit a native profile proof");
        var settings = generator.settings().value();
        var changed = new ChunkGeneratorSettings(new net.minecraft.world.gen.chunk.GenerationShapeConfig(-64, 384, 2, 2),
                settings.defaultBlock(), settings.defaultFluid(), settings.noiseRouter(), settings.surfaceRule(), settings.spawnTarget(),
                settings.seaLevel(), settings.mobGenerationDisabled(), settings.hasAquifers(), settings.oreVeins(), settings.usesLegacyRandom());
        var registry = new SimpleRegistry<ChunkGeneratorSettings>(RegistryKeys.CHUNK_GENERATOR_SETTINGS, Lifecycle.stable());
        Registry.register(registry, ChunkGeneratorSettings.OVERWORLD, changed);
        var custom = new LogicalChunkGenerator(generator.getBiomeSource(), registry.getEntry(ChunkGeneratorSettings.OVERWORLD).orElseThrow(), generator.logicalDimension());
        custom.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), generator.worldSeed());
        assertFalse(CanonicalLighting.nativeCompleteBand(custom.context(context.frame()), target), "a native key with a custom noise-cell shape still falls back");
        var source = new net.minecraft.world.chunk.ChunkProvider() {
            @Override public net.minecraft.world.chunk.light.LightSourceView getChunk(int x, int z) {
                return target.getPos().x == x && target.getPos().z == z ? target : null;
            }
            @Override public net.minecraft.world.BlockView getWorld() { return target; }
        };
        var nativeLight = new net.minecraft.world.chunk.light.LightingProvider(source, true, true);
        assertTrue(CanonicalLighting.nativeCompleteBand(nativeLight, context, target));
        var customLight = new net.minecraft.world.chunk.light.LightingProvider(source, true, true) { };
        assertFalse(CanonicalLighting.nativeCompleteBand(customLight, context, target));
        assertTrue(CanonicalLighting.needsSourceLight(customLight, context, target), "unsupported engines cannot skip the source solve without the initializer prerequisite");
    }

    private static LogicalChunkGenerator generator(String profile) {
        if (!profile.equals("amplified") && !profile.equals("large_biomes")) return DimensionGenerationProfileTest.generator(profile);
        var normal = DimensionGenerationProfileTest.generator("overworld");
        var lookup = WorldgenSampling.registries();
        var key = profile.equals("amplified") ? ChunkGeneratorSettings.AMPLIFIED : ChunkGeneratorSettings.LARGE_BIOMES;
        var result = new LogicalChunkGenerator(normal.getBiomeSource(), lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(key), normal.logicalDimension());
        result.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), normal.worldSeed());
        return result;
    }

    private static ProtoChunk chunk(GenerationContext context, HeightLimitView view, boolean custom) {
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var pos = new ChunkPos(-2, 3);
        var chunk = custom ? new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, view, biomes, null) { }
                : new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, view, biomes, null);
        int y = context.generator().generationBand().getBottomY() - context.yOffset();
        if (!chunk.isOutOfHeightLimit(y)) {
            var floor = chunk.getSection(chunk.getSectionIndex(y));
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                floor.setBlockState(x, y & 15, z, Blocks.DEEPSLATE.getDefaultState(), false);
        }
        chunk.setStatus(ChunkStatus.FEATURES);
        return chunk;
    }
}
