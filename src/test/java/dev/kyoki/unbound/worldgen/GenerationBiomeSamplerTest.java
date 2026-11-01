package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.dynamic.CodecHolder;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;
import net.minecraft.world.gen.structure.Structure;
import org.junit.jupiter.api.Test;

class GenerationBiomeSamplerTest {
    private static final StructureAccessor NO_STRUCTURES = new StructureAccessor(null, null, null) {
        @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) { return List.of(); }
    };

    @Test void installedNativeFactoryKeepsAllSixClimateBitsAndBiomePalettesAcrossProfilesAndFrames() throws Exception {
        var huge = ExactInteger.parse("2^(10^100)");
        for (String profile : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = generator(profile);
            var space = new SpaceId(generator.logicalDimension().toString());
            var frames = new FrameState[]{FrameState.zero(space),
                    new FrameState(new SimulationOrigin(space, ExactInteger.of(8), ExactInteger.of(-8)), ExactInteger.ZERO),
                    new FrameState(new SimulationOrigin(space, huge, huge.negate()), ExactInteger.ZERO).movedPages(1),
                    new FrameState(new SimulationOrigin(space, huge.negate(), huge), ExactInteger.ZERO).movedPages(-1)};
            for (int f = 0; f < frames.length; f++) {
                var context = generator.context(frames[f]);
                var noise = generator.noise(context);
                var settings = shifted(generator.settings().value(), context.yOffset());
                var nativeGenerator = new NoiseChunkGenerator(generator.getBiomeSource(), RegistryEntry.of(settings));
                var pos = new ChunkPos(f % 2 == 0 ? -1 : 0, f % 2 == 0 ? 0 : -1);
                var ordinary = chunk(pos, settings); var climateOnly = chunk(pos, settings);
                populate(nativeGenerator, context, noise, ordinary);
                context.call(() -> GenerationRawSource.isolated(() -> GenerationBiomeSampler.immutableBiomes(context, climateOnly, noise,
                        () -> nativeGenerator.populateBiomes(Runnable::run, noise, Blender.getNoBlending(), NO_STRUCTURES, climateOnly).join())));
                ordinary.setStatus(ChunkStatus.BIOMES); climateOnly.setStatus(ChunkStatus.BIOMES);
                compareBiomes(ordinary, climateOnly);
                var full = sampler(ordinary); var reduced = sampler(climateOnly);
                var expected = climate(full, noise, settings); var actual = climate(reduced, noise, settings);
                context.run(() -> {
                    var a = fields(expected); var b = fields(actual);
                    for (int y : new int[]{settings.generationShapeConfig().minimumY(), settings.generationShapeConfig().minimumY() + 64,
                            settings.generationShapeConfig().minimumY() + settings.generationShapeConfig().height() - 4})
                        for (int offset : new int[]{0, 7, 15}) {
                            var point = new DensityFunction.UnblendedNoisePos(pos.getStartX() + offset, y, pos.getStartZ() + 15 - offset);
                            for (int field = 0; field < 6; field++) assertEquals(Double.doubleToRawLongBits(a[field].sample(point)),
                                    Double.doubleToRawLongBits(b[field].sample(point)), profile + " field " + field + " frame " + context.frame());
                        }
                });
                if (profile.equals("overworld")) assertTrue(cacheSize(reduced) < cacheSize(full),
                        "the actual installed factory must omit unused native terrain graph binding");
                assertNull(GenerationContext.current());
            }
        }
    }

    @Test void foreignFactoriesCanonicalModeAndExceptionalCleanupKeepCompleteNativeSamplers() throws Exception {
        var generator = generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var noise = generator.noise(context); var settings = generator.settings().value();
        var nativeGenerator = new NoiseChunkGenerator(generator.getBiomeSource(), RegistryEntry.of(settings));
        var pos = new ChunkPos(-1, 0); var target = chunk(pos, settings); var control = chunk(pos, settings);
        populate(nativeGenerator, context, noise, control);
        var foreign = chunk(pos, settings);
        context.run(() -> GenerationRawSource.isolated(() -> GenerationBiomeSampler.immutableBiomes(context, target, noise,
                () -> nativeGenerator.populateBiomes(Runnable::run, noise, Blender.getNoBlending(), NO_STRUCTURES, foreign).join())));
        assertEquals(cacheSize(sampler(control)), cacheSize(sampler(foreign)), "another chunk cannot inherit the scope");
        var canonical = chunk(pos, settings);
        context.run(() -> GenerationRawSource.isolated(() -> GenerationBiomeSampler.immutableBiomes(context, canonical, noise,
                () -> context.withCanonicalY(() -> nativeGenerator.populateBiomes(Runnable::run, noise, Blender.getNoBlending(), NO_STRUCTURES, canonical).join()))));
        assertEquals(cacheSize(sampler(control)), cacheSize(sampler(canonical)), "a changed Y interpretation cannot inherit the scope");
        assertThrows(IllegalStateException.class, () -> context.call(() -> GenerationBiomeSampler.immutableBiomes(context, target, noise,
                () -> { throw new IllegalStateException("fixture"); })));
        populate(nativeGenerator, context, noise, target);
        assertEquals(cacheSize(sampler(control)), cacheSize(sampler(target)), "failed publication cannot leave the constructor scope active");
        assertNull(GenerationContext.current());
    }

    @Test void unknownDensityCallbackRetainsFullNativeConstruction() throws Exception {
        var sampling = new WorldgenSampling(17); var original = sampling.settings.value(); var router = original.noiseRouter();
        var visits = new AtomicInteger();
        DensityFunction custom = new DensityFunction.Base() {
            @Override public double sample(NoisePos pos) { return .125; }
            @Override public DensityFunction apply(DensityFunctionVisitor visitor) { visits.incrementAndGet(); return visitor.apply(this); }
            @Override public double minValue() { return .125; }
            @Override public double maxValue() { return .125; }
            @Override public CodecHolder<? extends DensityFunction> getCodecHolder() { throw new UnsupportedOperationException(); }
        };
        var customRouter = new NoiseRouter(router.barrierNoise(), router.fluidLevelFloodednessNoise(), router.fluidLevelSpreadNoise(), router.lavaNoise(),
                router.temperature(), router.vegetation(), router.continents(), router.erosion(), router.depth(), router.ridges(),
                router.initialDensityWithoutJaggedness(), custom, router.veinToggle(), router.veinRidged(), router.veinGap());
        var settings = new ChunkGeneratorSettings(original.generationShapeConfig(), original.defaultBlock(), original.defaultFluid(), customRouter,
                original.surfaceRule(), original.spawnTarget(), original.seaLevel(), original.mobGenerationDisabled(), original.hasAquifers(), original.oreVeins(), original.usesLegacyRandom());
        var generator = new LogicalChunkGenerator(sampling.biomes, RegistryEntry.of(settings), new Identifier(WorldgenSampling.SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = generator.context(FrameState.zero(WorldgenSampling.SPACE)); var noise = generator.noise(context);
        assertFalse(generator.tile(sampling.seed).nativeChart());
        var nativeGenerator = new NoiseChunkGenerator(generator.getBiomeSource(), RegistryEntry.of(settings));
        var target = chunk(new ChunkPos(0, 0), settings); var ordinary = chunk(new ChunkPos(0, 0), settings);
        populate(nativeGenerator, context, noise, ordinary); visits.set(0);
        context.run(() -> GenerationRawSource.isolated(() -> GenerationBiomeSampler.immutableBiomes(context, target, noise,
                () -> nativeGenerator.populateBiomes(Runnable::run, noise, Blender.getNoBlending(), NO_STRUCTURES, target).join())));
        assertTrue(visits.get() > 0, "unknown terrain callbacks must still be visited during native BIOMES construction");
        assertEquals(cacheSize(sampler(ordinary)), cacheSize(sampler(target)));
        assertNull(GenerationContext.current());
    }

    private static LogicalChunkGenerator generator(String profile) {
        if (!profile.equals("amplified")) return DimensionGenerationProfileTest.generator(profile);
        var sampling = new WorldgenSampling(0x71ca1L);
        var generator = new LogicalChunkGenerator(sampling.biomes, sampling.lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                .getOrThrow(ChunkGeneratorSettings.AMPLIFIED), new Identifier(WorldgenSampling.SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        return generator;
    }
    private static ChunkGeneratorSettings shifted(ChunkGeneratorSettings s, int offset) {
        var shape = s.generationShapeConfig();
        return new ChunkGeneratorSettings(new GenerationShapeConfig(shape.minimumY() - offset, shape.height(), shape.horizontalSize(), shape.verticalSize()),
                s.defaultBlock(), s.defaultFluid(), s.noiseRouter(), s.surfaceRule(), s.spawnTarget(), s.seaLevel() - offset,
                s.mobGenerationDisabled(), s.hasAquifers(), s.oreVeins(), s.usesLegacyRandom());
    }
    private static Registry<Biome> biomes() {
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }
    private static ProtoChunk chunk(ChunkPos pos, ChunkGeneratorSettings settings) {
        var shape = settings.generationShapeConfig();
        return new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(shape.minimumY(), shape.height()), biomes(), null);
    }
    private static void populate(NoiseChunkGenerator generator, GenerationContext context, NoiseConfig noise, Chunk chunk) {
        context.run(() -> GenerationRawSource.isolated(() -> generator.populateBiomes(Runnable::run, noise, Blender.getNoBlending(), NO_STRUCTURES, chunk).join()));
    }
    private static ChunkNoiseSampler sampler(Chunk chunk) {
        return chunk.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Native BIOMES must create its sampler"); });
    }
    private static MultiNoiseUtil.MultiNoiseSampler climate(ChunkNoiseSampler sampler, NoiseConfig noise, ChunkGeneratorSettings settings) throws Exception {
        var method = ChunkNoiseSampler.class.getDeclaredMethod("createMultiNoiseSampler", NoiseRouter.class, List.class);
        method.setAccessible(true); return (MultiNoiseUtil.MultiNoiseSampler)method.invoke(sampler, noise.getNoiseRouter(), settings.spawnTarget());
    }
    private static DensityFunction[] fields(MultiNoiseUtil.MultiNoiseSampler sampler) {
        return new DensityFunction[]{sampler.temperature(), sampler.humidity(), sampler.continentalness(), sampler.erosion(), sampler.depth(), sampler.weirdness()};
    }
    private static int cacheSize(ChunkNoiseSampler sampler) throws Exception {
        var field = ChunkNoiseSampler.class.getDeclaredField("actualDensityFunctionCache"); field.setAccessible(true);
        return ((Map<?, ?>)field.get(sampler)).size();
    }
    private static void compareBiomes(Chunk expected, Chunk actual) {
        assertEquals(expected.getSectionArray().length, actual.getSectionArray().length);
        for (int section = 0; section < expected.getSectionArray().length; section++)
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                assertEquals(expected.getSection(section).getBiome(x, y, z), actual.getSection(section).getBiome(x, y, z));
    }
}
