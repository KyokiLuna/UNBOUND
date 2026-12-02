package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.structure.Structure;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalBiomeQueriesTest {
    @BeforeAll static void bootstrap() { net.minecraft.SharedConstants.createGameVersion(); net.minecraft.Bootstrap.initialize(); }

    @Test void pointQueriesMatchActualNativeAndExtensionBiomePalettesAcrossFrames() {
        var biomes = biomes();
        var structures = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) { return List.of(); }
        };
        var position = new ChunkPos(-3, 2);
        for (String profile : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = generator(profile, null);
            var space = new SpaceId(generator.logicalDimension().toString());
            for (BigInteger horizontal : List.of(BigInteger.ZERO, BigInteger.TEN.pow(30).negate())) {
                var origin = new SimulationOrigin(space, horizontal, horizontal.negate());
                var sourceContext = generator.context(new FrameState(origin, BigInteger.ZERO));
                var source = new ProtoChunk(position, UpgradeData.NO_UPGRADE_DATA, generator.generationBand(), biomes, null);
                var nativeGenerator = new NoiseChunkGenerator(generator.getBiomeSource(), generator.settings());
                sourceContext.call(() -> sourceContext.withPhysicalY(() -> GenerationRawSource.isolated(() ->
                        nativeGenerator.populateBiomes(Runnable::run, generator.noise(sourceContext), Blender.getNoBlending(), structures, source).join())));
                source.setStatus(ChunkStatus.BIOMES);
                var nativePalettes = new GenerationRawSource.BiomeSnapshot(source);
                for (FrameState frame : new FrameState[]{new FrameState(origin, BigInteger.ZERO), new FrameState(origin, BigInteger.ZERO, -1),
                        new FrameState(origin, BigInteger.ZERO, 1), new FrameState(origin, BigInteger.TEN.pow(30)),
                        new FrameState(origin, BigInteger.TEN.pow(30).negate())}) {
                    var context = generator.context(frame);
                    var height = HeightLimitView.create(-128, 512);
                    var generated = new ProtoChunk(position, UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
                    if (generator.nativeStratum().physicalBand(frame.verticalOrigin(), height.getBottomY(), height.getTopY()).isPresent())
                        nativePalettes.projectTo(generated, -context.yOffset(), biomes);
                    else GenerationRawSource.BiomeSnapshot.fillVoid(generated, biomes);
                    VerticalTerrainGeneration.populateBiomes(context, generated, biomes, null);
                    generated.setStatus(ChunkStatus.BIOMES);
                    var query = new LogicalBiomeQueries(context, biomes);
                    for (int y : new int[]{-128, -68, -64, -4, 0, 124, 128, 252, 256, 316, 320, 380})
                        for (int dx : new int[]{0, 4, 12}) for (int dz : new int[]{0, 12}) {
                            int x = position.getStartX() + dx, z = position.getStartZ() + dz;
                            assertEquals(generated.getBiomeForNoiseGen(x / 4, y / 4, z / 4), query.sample(x / 4, y / 4, z / 4),
                                    profile + " " + frame + " at " + x + "," + y + "," + z);
                        }
                    assertNull(GenerationContext.current(), "runtime queries cannot leave a generation scope active");
                }
            }
        }
    }

    @Test void fixedSourceLocateIncludesGeneratedStrataAndEndVoidBeforeAnyNativeYConversion() {
        var biomes = biomes();
        var fixed = new FixedBiomeSource(biomes.entryOf(BiomeKeys.DESERT));
        var generator = generator("overworld", fixed);
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var query = new LogicalBiomeQueries(context, biomes);
        assertTrue(query.sample(0, 16, 0).matchesKey(BiomeKeys.DESERT));
        Predicate<RegistryEntry<Biome>> caves = entry -> entry.matchesKey(BiomeKeys.LUSH_CAVES)
                || entry.matchesKey(BiomeKeys.DRIPSTONE_CAVES) || entry.matchesKey(BiomeKeys.DEEP_DARK);
        var found = query.locate(new BlockPos(4, 64, 8), 32, 16, 32, caves, bounds(-128, 384));
        assertNotNull(found, "native getBiomes prefilter must include extension biomes absent from the fixed source");
        assertEquals(new BlockPos(4, -96, 8), found.getFirst(), "retain vanilla's center-first vertical encounter order");
        assertTrue(caves.test(found.getSecond()));

        for (String profile : new String[]{"overworld", "amplified", "nether", "end"}) {
            var settings = generator(profile, null).settings();
            var neverNativeBiome = new BiomeSource() {
                @Override protected Codec<? extends BiomeSource> getCodec() { throw new UnsupportedOperationException(); }
                @Override protected Stream<RegistryEntry<Biome>> biomeStream() { return Stream.of(biomes.entryOf(BiomeKeys.DESERT)); }
                @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
                    throw new AssertionError("distant extension/void queried the native biome source");
                }
            };
            var noNativeNoise = new LogicalChunkGenerator(neverNativeBiome, settings, new Identifier("unbound", "query_" + profile));
            noNativeNoise.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 41);
            var space = new SpaceId(noNativeNoise.logicalDimension().toString());
            for (BigInteger vertical : List.of(BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate())) {
                var far = new LogicalBiomeQueries(noNativeNoise.context(new FrameState(FrameState.zero(space).origin(), vertical)), biomes);
                var biome = far.sample(-7, 0, 11);
                if (profile.equals("end") || profile.equals("overworld") && vertical.signum() > 0)
                    assertTrue(biome.matchesKey(BiomeKeys.THE_VOID));
                else if (profile.equals("nether")) assertTrue(biome.matchesKey(BiomeKeys.NETHER_WASTES)
                        || biome.matchesKey(BiomeKeys.BASALT_DELTAS) || biome.matchesKey(BiomeKeys.SOUL_SAND_VALLEY));
                else if (profile.equals("amplified") && vertical.signum() > 0)
                    assertTrue(List.of(BiomeKeys.GROVE, BiomeKeys.TAIGA, BiomeKeys.FOREST, BiomeKeys.BIRCH_FOREST, BiomeKeys.MEADOW, BiomeKeys.PLAINS, BiomeKeys.MUSHROOM_FIELDS)
                            .stream().anyMatch(biome::matchesKey));
                else assertTrue(caves.test(biome));
            }
        }
        var end = generator("end", null);
        var endQuery = new LogicalBiomeQueries(end.context(FrameState.zero(new SpaceId(end.logicalDimension().toString()))), biomes);
        var voidResult = endQuery.locate(new BlockPos(4, 300, 8), 32, 16, 32,
                entry -> entry.matchesKey(BiomeKeys.THE_VOID), bounds(-128, 384));
        assertEquals(Pair.of(new BlockPos(4, 300, 8), biomes.entryOf(BiomeKeys.THE_VOID)), voidResult);
    }

    @Test void locateUsesTheActualNativeSpiralAndUnboundGeneratorQueriesRemainUntouched() {
        var biomes = biomes();
        var calls = new ArrayList<BlockPos>();
        var contexts = new ArrayList<GenerationContext>();
        var source = new BiomeSource() {
            @Override protected Codec<? extends BiomeSource> getCodec() { throw new UnsupportedOperationException(); }
            @Override protected Stream<RegistryEntry<Biome>> biomeStream() { return Stream.of(biomes.entryOf(BiomeKeys.PLAINS), biomes.entryOf(BiomeKeys.DESERT)); }
            @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
                calls.add(new BlockPos(x, y, z)); contexts.add(GenerationContext.current());
                return biomes.entryOf(x == 4 && z == 0 ? BiomeKeys.DESERT : BiomeKeys.PLAINS);
            }
        };
        var generator = generator("overworld", source);
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var sampling = new WorldgenSampling(41);
        var origin = new BlockPos(0, 16, 0); var view = bounds(0, 32);
        Predicate<RegistryEntry<Biome>> desert = entry -> entry.matchesKey(BiomeKeys.DESERT);
        var expected = source.locateBiome(origin, 16, 16, 8, desert, sampling.vanillaNoise.getMultiNoiseSampler(), view);
        var expectedCalls = List.copyOf(calls); calls.clear(); contexts.clear();
        var actual = new LogicalBiomeQueries(context, biomes).locate(origin, 16, 16, 8, desert, view);
        assertEquals(expected, actual); assertEquals(expectedCalls, calls);
        assertEquals(new BlockPos(16, 16, 0), actual.getFirst());
        assertTrue(contexts.stream().allMatch(active -> active == context));
        assertNull(GenerationContext.current());

        var vanilla = new NoiseChunkGenerator(source, sampling.settings);
        calls.clear(); contexts.clear();
        assertEquals(biomes.entryOf(BiomeKeys.DESERT), LogicalBiomeQueries.stored(null, vanilla, source, 4, 4, 0, sampling.vanillaNoise.getMultiNoiseSampler()));
        assertNull(contexts.get(0), "unbound worlds retain their original biome source and sampler call");
        calls.clear(); contexts.clear();
        assertEquals(expected, LogicalBiomeQueries.locate(null, vanilla, source, origin, 16, 16, 8, desert,
                sampling.vanillaNoise.getMultiNoiseSampler(), view));
        assertEquals(expectedCalls, calls); assertTrue(contexts.stream().allMatch(active -> active == null));
    }

    private static LogicalChunkGenerator generator(String profile, BiomeSource source) {
        var nativeGenerator = DimensionGenerationProfileTest.generator(profile.equals("amplified") ? "overworld" : profile);
        var settings = profile.equals("amplified") ? WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                .getOrThrow(ChunkGeneratorSettings.AMPLIFIED) : nativeGenerator.settings();
        var result = new LogicalChunkGenerator(source == null ? nativeGenerator.getBiomeSource() : source, settings, nativeGenerator.logicalDimension());
        result.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        return result;
    }

    private static Registry<Biome> biomes() {
        var result = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(result, entry.registryKey(), entry.value()));
        return result;
    }

    private static WorldView bounds(int bottom, int top) {
        return (WorldView)Proxy.newProxyInstance(WorldView.class.getClassLoader(), new Class<?>[]{WorldView.class}, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "getBottomY" -> bottom;
                case "getTopY" -> top;
                case "getHeight" -> top - bottom;
                default -> throw new AssertionError("Biome lookup attempted world/chunk work: " + method.getName());
            };
        });
    }
}
