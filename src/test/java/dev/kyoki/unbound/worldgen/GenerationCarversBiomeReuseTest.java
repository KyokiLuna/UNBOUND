package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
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
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class GenerationCarversBiomeReuseTest {
    @Test void completedCarversProvideNativeBiomeAndStructureStateWithoutRunningEitherNativeFactory() {
        var sampling = new WorldgenSampling(0x4341525642494fL);
        var biomes = biomes(sampling);
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        for (BigInteger tile : List.of(BigInteger.ZERO, BigInteger.TEN.pow(30).negate())) {
            var context = sampling.logical.context(WorldgenSampling.tileFrame(tile, tile.negate()));
            var source = nativeBiomes(sampling, biomes, context);
            var expected = new GenerationRawSource.BiomeSnapshot(source);
            var piece = new DesertTempleGenerator(Random.create(17), source.getPos().getStartX(), source.getPos().getStartZ());
            int pieceX = piece.getBoundingBox().getMinX();
            source.setStructureStart(structure, new StructureStart(structure, source.getPos(), 2, new StructurePiecesList(List.of(piece))));
            source.addStructureReference(structure, new ChunkPos(-4, 7).toLong());
            source.addStructureReference(structure, new ChunkPos(5, -8).toLong());
            var terrain = source.getPos().getBlockPos(2, 70, 3);
            source.setStatus(ChunkStatus.CARVERS);
            source.setBlockState(terrain, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            source.markBlockForPostProcessing(terrain);
            var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); source.addEntity(entity);
            var snapshot = context.call(() -> GenerationChunkSnapshot.capture(source, biomes, structures));
            var nativeReferenceFactory = new AtomicInteger(); var nativeBiomeFactory = new AtomicInteger();
            for (int page : new int[]{0, -1, 1}) {
                var consumer = sampling.logical.context(new FrameState(context.frame().origin(), BigInteger.ZERO, page));
                var view = consumer.call(() -> GenerationRawSource.biomeInput(snapshot, () -> {
                    nativeReferenceFactory.incrementAndGet(); nativeBiomeFactory.incrementAndGet();
                    throw new AssertionError("Completed CARVERS must not rebuild native references or BIOMES");
                }));
                assertSame(ChunkStatus.BIOMES, view.getStatus());
                assertEquals(source.getPos(), view.getPos());
                assertEquals(source.getBottomY(), view.getBottomY()); assertEquals(source.getHeight(), view.getHeight());
                assertEquals(source.getStructureReferences(structure), view.getStructureReferences(structure));
                assertEquals(2, view.getStructureStart(structure).getReferences());
                assertEquals(pieceX, view.getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinX());
                assertTrue(view.getBlockState(terrain).isAir());
                assertTrue(view.getEntities().isEmpty()); assertEquals(0, view.getBlockTickScheduler().getTickCount());
                assertTrue(java.util.Arrays.stream(view.getPostProcessingLists()).allMatch(list -> list == null || list.isEmpty()));
                var samplerFactories = new AtomicInteger();
                assertNull(view.getOrCreateChunkNoiseSampler(ignored -> { samplerFactories.incrementAndGet(); return null; }));
                assertEquals(1, samplerFactories.get(), "a compact BIOMES view must retain no mutable native sampler");
                var projected = chunk(biomes); expected.projectTo(projected, 0, biomes);
                assertBiomesEqual(projected, view);

                // Mutation crosses palette growth, structure-piece and primitive-reference ownership boundaries.
                var mutable = mutableBiomes(view, 0);
                var entries = biomes.streamEntries().limit(12).toList();
                for (int i = 0; i < entries.size(); i++) mutable.swapUnsafe(i & 3, 0, i / 4, entries.get(i));
                view.getStructureStart(structure).getChildren().get(0).translate(100, 0, 0);
                view.getStructureStart(structure).incrementReferences();
                view.getStructureReferences(structure).clear();
                view.setBlockState(terrain, Blocks.GOLD_BLOCK.getDefaultState(), false);
                var next = consumer.call(snapshot::biomesView);
                assertBiomesEqual(projected, next);
                assertEquals(pieceX, next.getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinX());
                assertEquals(2, next.getStructureStart(structure).getReferences());
                assertEquals(2, next.getStructureReferences(structure).size());
                assertTrue(next.getBlockState(terrain).isAir());
                assertTrue(snapshot.instantiate().getBlockState(terrain).isOf(Blocks.DIAMOND_BLOCK));
                assertEquals(pieceX, piece.getBoundingBox().getMinX());
            }
            assertEquals(0, nativeReferenceFactory.get()); assertEquals(0, nativeBiomeFactory.get());
        }
        assertNull(GenerationContext.current());
    }

    @Test void missingRawKeepsTheOriginalNativeBiomeFactoryAndItsSamplerAvailableForTheInlineOwner() {
        var sampling = new WorldgenSampling(1729);
        var biomes = biomes(sampling);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ONE.negate(), BigInteger.ONE));
        var nativeReferenceFactory = new AtomicInteger(); var nativeBiomeFactory = new AtomicInteger();
        var built = context.call(() -> GenerationRawSource.biomeInput(null, () -> {
            nativeReferenceFactory.incrementAndGet();
            nativeBiomeFactory.incrementAndGet();
            return nativeBiomes(sampling, biomes, context);
        }));
        assertEquals(1, nativeReferenceFactory.get()); assertEquals(1, nativeBiomeFactory.get());
        assertSame(ChunkStatus.BIOMES, built.getStatus());
        var sampler = built.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Native factory lost its sampler"); });
        assertNotNull(sampler);
        var handoff = new GenerationRawSource.BiomeHandoff(); handoff.offer(built);
        assertSame(built, handoff.take()); assertNull(handoff.take());
        assertSame(sampler, built.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Handoff lost its sampler"); }));
        var failure = new IllegalStateException("native BIOMES failure");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> GenerationRawSource.biomeInput(null, () -> { throw failure; })));
    }

    @Test void featureSnapshotsCannotSupplyAnEarlierBiomeStage() {
        var sampling = new WorldgenSampling(4);
        var biomes = biomes(sampling);
        var source = chunk(biomes); source.setStatus(ChunkStatus.FEATURES);
        var snapshot = GenerationChunkSnapshot.capture(source, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
        assertThrows(IllegalArgumentException.class, snapshot::biomesView);
    }

    private static ProtoChunk nativeBiomes(WorldgenSampling sampling, Registry<Biome> biomes, GenerationContext context) {
        var source = chunk(biomes);
        var structures = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) { return List.of(); }
        };
        var nativeGenerator = new NoiseChunkGenerator(sampling.logical.getBiomeSource(), sampling.logical.settings());
        context.call(() -> context.withPhysicalY(() -> GenerationRawSource.isolated(() -> nativeGenerator.populateBiomes(
                Runnable::run, sampling.logical.noise(context), Blender.getNoBlending(), structures, source).join())));
        source.setStatus(ChunkStatus.BIOMES);
        return source;
    }

    private static Registry<Biome> biomes(WorldgenSampling sampling) {
        var result = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(result, entry.registryKey(), entry.value()));
        return result;
    }

    private static ProtoChunk chunk(Registry<Biome> biomes) {
        return new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
    }

    private static void assertBiomesEqual(ProtoChunk expected, ProtoChunk actual) {
        assertEquals(expected.countVerticalSections(), actual.countVerticalSections());
        for (int i = 0; i < expected.countVerticalSections(); i++) {
            assertTrue(actual.getSection(i).isEmpty(), "BIOMES reuses no CARVERS blocks");
            for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                assertEquals(expected.getSection(i).getBiome(x, y, z), actual.getSection(i).getBiome(x, y, z));
        }
    }

    @SuppressWarnings("unchecked")
    private static PalettedContainer<RegistryEntry<Biome>> mutableBiomes(ProtoChunk chunk, int section) {
        return (PalettedContainer<RegistryEntry<Biome>>)chunk.getSection(section).getBiomeContainer();
    }
}
