package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import com.mojang.serialization.Codec;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeCoords;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class GenerationRawSourceTest {
    @Test void independentHeadersReuseTheExactNativeCarverSettingsFromTheirCapturedColumn() {
        var sampling = new WorldgenSampling(0x434152564552L);
        var counting = new CountingBiomes(sampling.biomes);
        var generator = new LogicalChunkGenerator(counting, sampling.settings, new Identifier(WorldgenSampling.SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var sections = new GenerationHeaderSections(WorldgenSampling.HEIGHT, biomes);
        var pyramid = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var far = BigInteger.TEN.pow(12).divide(BigInteger.valueOf(WorldgenSampling.TILE));
        for (BigInteger tile : List.of(BigInteger.ZERO, far)) {
            var context = generator.context(WorldgenSampling.tileFrame(tile, tile.negate()));
            var source = new ProtoChunk(new ChunkPos(3, -5), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
            source.setStatus(ChunkStatus.STRUCTURE_STARTS);
            var piece = new DesertTempleGenerator(Random.create(1), source.getPos().getStartX(), source.getPos().getStartZ());
            source.setStructureStart(pyramid, new StructureStart(pyramid, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
            var block = source.getPos().getBlockPos(1, 70, 1);
            source.setBlockState(block, Blocks.STONE.getDefaultState(), false);
            int x = BiomeCoords.fromBlock(source.getPos().getStartX()), z = BiomeCoords.fromBlock(source.getPos().getStartZ());
            // Exact native NoiseChunkGenerator.carve:232 selector, using the real vanilla biome source and production sampler.
            var expected = context.call(() -> generator.getGenerationSettings(sampling.biomes.getBiome(x, 0, z,
                    generator.noise(context).getMultiNoiseSampler())));
            counting.calls = 0;
            var headers = context.call(() -> new GenerationRawSource.Starts(source, biomes, structures));
            assertEquals(1, counting.calls, "resolve the real native selector once when the column header is captured");
            assertSame(context, counting.context); assertEquals(x, counting.x); assertEquals(0, counting.y); assertEquals(z, counting.z);
            var consumer = generator.context(WorldgenSampling.tileFrame(tile.add(BigInteger.ONE), tile.negate()));
            ProtoChunk first = consumer.call(headers::instantiate), second = headers.instantiate();
            assertNotSame(first, second);
            var fallback = new AtomicInteger();
            assertSame(expected, first.getOrCreateGenerationSettings(() -> { fallback.incrementAndGet(); return expected; }));
            assertSame(expected, second.getOrCreateGenerationSettings(() -> { fallback.incrementAndGet(); return expected; }));
            assertTrue(first.getStructureStart(pyramid).hasChildren(), "ordinary STARTS clones retain the recorded structure");
            var carrier = consumer.call(() -> headers.carverSettingsCarrier(sections));
            assertEquals(source.getPos(), carrier.getPos());
            assertSame(expected, carrier.getOrCreateGenerationSettings(() -> { fallback.incrementAndGet(); return expected; }));
            assertTrue(carrier.getStructureStarts().isEmpty(), "the native carver settings read does not clone structure pieces");
            assertTrue(carrier.getBlockState(block).isAir(), "the carrier owns only the native settings memo");
            assertEquals(0, fallback.get(), "each independent header must retain the native memo, even under another consumer context");
            assertEquals(1, counting.calls, "cloning headers must not select the same column's biome again");
        }
    }

    /** Counts real source calls; its answer is always delegated to vanilla's actual biome classifier. */
    private static final class CountingBiomes extends BiomeSource {
        private final BiomeSource delegate;
        int calls, x, y, z;
        GenerationContext context;
        CountingBiomes(BiomeSource delegate) { this.delegate = delegate; }
        @Override protected Codec<? extends BiomeSource> getCodec() { throw new UnsupportedOperationException("The counting fixture is not serialized"); }
        @Override protected Stream<RegistryEntry<Biome>> biomeStream() { return delegate.getBiomes().stream(); }
        @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
            calls++; this.x = x; this.y = y; this.z = z; context = GenerationContext.current();
            return delegate.getBiome(x, y, z, sampler);
        }
    }

    @Test void cachedStructureHeadersReturnIndependentRealPiecesAndNoTerrain() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        ProtoChunk source = new ProtoChunk(new ChunkPos(3, -5), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
        source.setStatus(ChunkStatus.STRUCTURE_STARTS);
        var structure = lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var piece = new DesertTempleGenerator(Random.create(1), source.getPos().getStartX(), source.getPos().getStartZ());
        int originalX = piece.getBoundingBox().getMinX();
        source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
        var pos = source.getPos().getBlockPos(1, 70, 1);
        source.setBlockState(pos, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        var headers = new GenerationRawSource.Starts(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        assertNull(headers.carverSettingsCarrier(new GenerationHeaderSections(WorldgenSampling.HEIGHT, biomes)),
                "a STARTS snapshot without a captured selector falls back to vanilla");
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
