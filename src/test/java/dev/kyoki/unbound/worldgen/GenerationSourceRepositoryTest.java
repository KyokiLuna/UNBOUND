package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.StructureContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class GenerationSourceRepositoryTest {
    @Test void completedMergedEvictionReadsThePrivateStageWithoutRebuildingOrRetainingDecodedEntries() throws Exception {
        var sampling = new WorldgenSampling(31);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS,
                WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var pos = new ChunkPos(-3, 5);
        var source = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, sampling.logical.generationBand(), biomes, null);
        var at = new BlockPos(pos.getStartX() + 3, -24, pos.getStartZ() + 7);
        source.setBlockState(at, Blocks.GLOWSTONE.getDefaultState(), false);
        source.setStatus(ChunkStatus.FEATURES);
        var pristine = context.call(() -> GenerationChunkSnapshot.capture(source, biomes, structures));
        var builds = new AtomicInteger();
        try (var store = new DerivedGenerationStore(context, biomes, structures)) {
            var cache = new FeatureIsolation.CompletedCache(1, 0, new GenerationStageWork(), () -> store);
            var first = cache.column(pos.toLong(), () -> { builds.incrementAndGet(); return pristine; });
            first.instantiate().setBlockState(at, Blocks.AIR.getDefaultState(), false);
            var restored = cache.column(pos.toLong(), () -> {
                builds.incrementAndGet(); throw new AssertionError("eviction repeated the completed MERGED stage");
            });
            assertEquals(1, builds.get());
            assertNotSame(first, restored);
            assertTrue(restored.instantiate().getBlockState(at).isOf(Blocks.GLOWSTONE),
                    "mutable recipients cannot become pristine generation inputs");
            assertEquals(0, cache.size()); assertEquals(0, cache.retainedBytes());
        }
    }

    @Test void verticalPagesReuseCompletedNativeLightWithPrivatePopulationGeometry() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        var zero = generator.context(frame);
        var positive = generator.context(frame.movedPages(1));
        var negative = generator.context(frame.movedPages(-1));
        var original = generator.sourceRepository(zero);
        var builds = new AtomicInteger();
        var center = new ChunkPos(0, 0);
        var terrain = terrain();
        var completed = original.completed().light(center.toLong(), () -> {
            builds.incrementAndGet(); return CanonicalLighting.complete(center, terrain, true);
        });
        for (var target : new GenerationContext[]{positive, negative, zero}) {
            var current = generator.sourceRepository(target);
            assertSame(original, current, "a vertical projection keeps the completed native source DAG");
            current.requireCompatible(target);
            assertSame(completed, current.completed().light(center.toLong(), () -> {
                throw new AssertionError("a page shift repeated the completed native LIGHT solve");
            }));
            assertEquals(0, current.context().frame().originYBlocks().signum());
            assertTrue(current.completed().retainedBytes() <= 32L << 20);
        }
        assertEquals(1, builds.get());
        assertEquals(ExactInteger.of(256), positive.frame().originYBlocks());
        assertEquals(ExactInteger.of(-256), negative.frame().originYBlocks());
        var emitter = new BlockPos(8, 8, 8);
        assertEquals(15, completed.populationLighting().get(LightType.BLOCK).getLightLevel(emitter));
        var first = completed.populationTerrain(); var second = completed.populationTerrain();
        first.get(center.toLong()).setBlockState(emitter, Blocks.AIR.getDefaultState(), false);
        assertTrue(second.get(center.toLong()).getBlockState(emitter).isOf(Blocks.GLOWSTONE));
        assertEquals(15, completed.populationLighting().get(LightType.BLOCK).getLightLevel(emitter));
    }

    @Test void exactHorizontalAndGeneratorIdentityRejectMismatchedConsumers() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        var zero = generator.context(frame);
        var repository = generator.sourceRepository(zero);
        var horizontal = generator.context(frame.moved(BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO));
        assertFalse(repository.matches(horizontal));
        assertThrows(IllegalArgumentException.class, () -> repository.requireCompatible(horizontal));
        assertNotSame(repository, generator.sourceRepository(horizontal));
        assertNotSame(repository, generator.sourceRepository(zero), "the generator retains only its current horizontal repository");
        var foreign = DimensionGenerationProfileTest.generator("overworld").context(frame);
        assertFalse(repository.matches(foreign));
        assertThrows(IllegalArgumentException.class, () -> repository.requireCompatible(foreign));
        assertThrows(IllegalArgumentException.class, () -> new GenerationSourceRepository(generator, foreign));
        assertTrue(repository.matches(zero), "a previous in-flight consumer keeps its captured source owner");
    }

    @Test void sameSeedSamplingResetDropsNativeSamplerAndCompletedScopes() throws Exception {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        var oldContext = generator.context(frame);
        var original = generator.sourceRepository(oldContext);
        var noise = generator.noise(oldContext);
        var tile = generator.tile(generator.worldSeed());
        generator.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), generator.worldSeed());
        assertThrows(IllegalArgumentException.class, () -> generator.sourceRepository(oldContext));
        var fresh = generator.context(frame);
        var replacement = generator.sourceRepository(fresh);
        assertNotSame(original, replacement);
        assertFalse(replacement.matches(oldContext));
        assertFalse(original.matches(fresh));
        assertNotSame(noise, generator.noise(fresh));
        assertNotSame(tile, generator.tile(generator.worldSeed()));
        // Exercise the real frame-only fast path without binding a server world: the
        // cached payload is deliberately irrelevant because a stale scope must reject
        // before it can return any payload, including an unavailable one.
        var features = Class.forName(LogicalChunkGenerator.class.getName() + "$Features");
        var constructor = features.getDeclaredConstructor(FrameState.class, FeatureIsolation.class);
        constructor.setAccessible(true);
        var cached = LogicalChunkGenerator.class.getDeclaredField("features"); cached.setAccessible(true);
        cached.set(generator, constructor.newInstance(frame, null));
        var isolation = LogicalChunkGenerator.class.getDeclaredMethod("isolation", GenerationContext.class); isolation.setAccessible(true);
        var failure = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> isolation.invoke(generator, oldContext));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
    }

    private static Map<Long, GenerationChunkSnapshot> terrain() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var result = new LinkedHashMap<Long, GenerationChunkSnapshot>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var chunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 32), biomes, null);
            if (x == 0 && z == 0) chunk.setBlockState(new BlockPos(8, 8, 8), Blocks.GLOWSTONE.getDefaultState(), false);
            chunk.setStatus(ChunkStatus.FEATURES);
            result.put(chunk.getPos().toLong(), GenerationChunkSnapshot.capture(chunk, biomes,
                    new StructureContext(null, DynamicRegistryManager.EMPTY, null)));
        }
        return result;
    }
}
