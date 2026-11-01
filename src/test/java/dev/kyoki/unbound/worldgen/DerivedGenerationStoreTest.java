package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.ColdBacking;
import dev.kyoki.unbound.pager.Pager;
import dev.kyoki.unbound.pager.PagerConfig;
import dev.kyoki.unbound.pager.StoredChunk;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.StructureContext;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DerivedGenerationStoreTest {
    @TempDir Path directory;

    @Test void firstLightPopulationSurvivesEvictionWithoutReacquiringTheLightEngine() throws Exception {
        var fixture = fixture(); var center = new ChunkPos(0, 0);
        var terrain = new LinkedHashMap<Long, GenerationChunkSnapshot>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var pos = new ChunkPos(x, z);
            terrain.put(pos.toLong(), fixture.snapshot(pos, ChunkStatus.FEATURES, Blocks.STONE));
        }
        var solves = new AtomicInteger(); var populations = new AtomicInteger();
        var expected = populationEntity("first LIGHT");
        try (var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(), directory)) {
            var cache = new FeatureIsolation.CompletedCache(1, 32L << 20, new GenerationStageWork(), () -> store);
            var completed = cache.light(center.toLong(), () -> {
                solves.incrementAndGet(); return CanonicalLighting.complete(center, terrain, true);
            });
            cache.preparePopulation(center.toLong(), fixture.context(), completed, ready -> {
                assertSame(completed, ready, "population must consume this first LIGHT's actual completed engine");
                populations.incrementAndGet(); return List.of(expected);
            });
            cache.column(ChunkPos.toLong(2, 0), () -> fixture.snapshot(new ChunkPos(2, 0), ChunkStatus.FEATURES, Blocks.AIR));
            assertEquals(1, cache.size(), "the one-entry LRU has evicted both LIGHT and POPULATION");
            var restored = cache.population(center.toLong(), fixture.context(), () -> {
                throw new AssertionError("SPAWN must not reacquire an evicted LIGHT engine");
            });
            assertEquals(List.of(expected), restored);
            restored.get(0).getCompound("data").putString("name", "recipient mutation");
            assertEquals(List.of(expected), cache.population(center.toLong(), fixture.context(), () -> {
                throw new AssertionError("a second recipient repeated population");
            }));
            assertEquals(1, solves.get()); assertEquals(1, populations.get());
            assertTrue(cache.retainedBytes() <= 32L << 20);
            assertEquals(0, store.warmBytes());
        }
    }

    @Test void populationPayloadsKeepEmptyResultsExactOwnersAndIndependentEntityNbt() throws Exception {
        var fixture = fixture();
        var backing = new FailingBacking();
        var config = new PagerConfig(0, PagerConfig.defaults(LogicalChunkGenerator.WORLDGEN_VERSION).openRegionLimit(),
                PagerConfig.Durability.BATCH, LogicalChunkGenerator.WORLDGEN_VERSION);
        try (var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(),
                UUID.randomUUID(), new Pager(backing, config), null)) {
            assertNull(store.readPopulation(fixture.context(), -2, 3));
            store.writePopulation(fixture.context(), -2, 3, List.of());
            assertEquals(List.of(), store.readPopulation(fixture.context(), -2, 3), "empty population is a completed result, not a miss");
            var entity = populationEntity("saved");
            store.writePopulation(fixture.context(), -2, 3, List.of(entity));
            entity.getCompound("data").putString("name", "writer mutation");
            var first = store.readPopulation(fixture.context(), -2, 3);
            first.get(0).getCompound("data").putString("name", "reader mutation");
            assertEquals(List.of(populationEntity("saved")), store.readPopulation(fixture.context(), -2, 3));
            var foreign = fixture.context().generator().context(fixture.context().frame()
                    .moved(java.math.BigInteger.ONE, java.math.BigInteger.ZERO, java.math.BigInteger.ZERO));
            assertThrows(IllegalArgumentException.class, () -> store.readPopulation(foreign, -2, 3));
            assertThrows(IllegalArgumentException.class, () -> store.writePopulation(foreign, -2, 3, List.of()));

            var key = backing.values.keySet().iterator().next();
            var original = backing.values.get(key);
            NbtCompound data;
            try (var input = new DataInputStream(new ByteArrayInputStream(original.payload()))) { data = NbtIo.read(input); }
            data.putUuid("scope", UUID.randomUUID());
            try (var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes)) {
                NbtIo.write(data, output); output.flush();
                backing.values.put(key, new StoredChunk(bytes.toByteArray(), original.worldgenVersion()));
            }
            assertThrows(IllegalArgumentException.class, () -> store.readPopulation(fixture.context(), -2, 3),
                    "another disposable lifetime cannot supply this owner's entities");
            backing.values.put(key, original);
            backing.failRead = true;
            assertThrows(UncheckedIOException.class, () -> store.readPopulation(fixture.context(), -2, 3));
            backing.failRead = false; backing.corrupt = true;
            assertThrows(UncheckedIOException.class, () -> store.readPopulation(fixture.context(), -2, 3));
            backing.corrupt = false; backing.failWrite = true;
            assertThrows(UncheckedIOException.class, () -> store.writePopulation(fixture.context(), -2, 3, List.of()));
            var cache = new FeatureIsolation.CompletedCache(1, 32L << 20, new GenerationStageWork(), () -> store);
            var builds = new AtomicInteger();
            assertThrows(UncheckedIOException.class, () -> cache.population(0L, fixture.context(), () -> {
                builds.incrementAndGet(); return List.of(populationEntity("failed publication"));
            }));
            assertEquals(0, cache.size(), "a failed spill must not publish a successful POPULATION stage");
            backing.failWrite = false;
            assertEquals(List.of(populationEntity("retry")), cache.population(0L, fixture.context(), () -> {
                builds.incrementAndGet(); return List.of(populationEntity("retry"));
            }));
            assertEquals(2, builds.get());
        }
    }

    private static NbtCompound populationEntity(String name) {
        var data = new NbtCompound(); data.putString("name", name);
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.put("data", data);
        return entity;
    }

    @Test void bothStagesSurviveRealCacheEvictionWithoutRetainingWarmBytes() throws Exception {
        var fixture = fixture();
        var generator = fixture.context().generator();
        var raw = new GenerationPayloadCache<GenerationChunkSnapshot>(1, 1L << 20, GenerationChunkSnapshot::retainedBytes);
        var merged = new FeatureIsolation.CompletedCache(1, 1L << 20);
        Path owned;
        try (var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(), directory)) {
            owned = store.directory();
            var carvers = fixture.snapshot(new ChunkPos(-2, 3), ChunkStatus.CARVERS, Blocks.STONE);
            var features = fixture.snapshot(new ChunkPos(-2, 3), ChunkStatus.FEATURES, Blocks.DIAMOND_BLOCK);
            store.write(ChunkStatus.CARVERS, carvers); store.write(ChunkStatus.FEATURES, features);
            raw.put(carvers.pos().toLong(), carvers);
            raw.put(0L, fixture.snapshot(new ChunkPos(0, 0), ChunkStatus.CARVERS, Blocks.AIR));
            merged.column(features.pos().toLong(), () -> features);
            merged.column(0L, () -> fixture.snapshot(new ChunkPos(0, 0), ChunkStatus.FEATURES, Blocks.AIR));
            assertNull(raw.get(carvers.pos().toLong()), "the ordinary raw LRU really evicted its entry");
            assertTrue(merged.size() <= 1);
            assertTrue(store.read(ChunkStatus.CARVERS, -2, 3).instantiate().getBlockState(carvers.pos().getBlockPos(2, 4, 3)).isOf(Blocks.STONE));
            var restored = store.read(ChunkStatus.FEATURES, -2, 3);
            assertTrue(restored.instantiate().getBlockState(features.pos().getBlockPos(2, 4, 3)).isOf(Blocks.DIAMOND_BLOCK));
            restored.instantiate().setBlockState(features.pos().getBlockPos(2, 4, 3), Blocks.AIR.getDefaultState(), false);
            assertTrue(store.read(ChunkStatus.FEATURES, -2, 3).instantiate().getBlockState(features.pos().getBlockPos(2, 4, 3)).isOf(Blocks.DIAMOND_BLOCK));
            assertNull(store.read(ChunkStatus.CARVERS, 8, 9));
            assertEquals(0, store.warmBytes(), "spilled payloads do not add another retained RAM cache");
            assertTrue(Files.isDirectory(owned));
            var foreignContext = generator.context(fixture.context().frame().moved(java.math.BigInteger.ONE, java.math.BigInteger.ZERO, java.math.BigInteger.ZERO));
            var foreign = new Fixture(foreignContext, fixture.biomes(), fixture.structures())
                    .snapshot(carvers.pos(), ChunkStatus.CARVERS, Blocks.GOLD_BLOCK);
            assertThrows(IllegalArgumentException.class, () -> store.write(ChunkStatus.CARVERS, foreign),
                    "a same-seed neighboring frame cannot relabel its terrain with this store's scope");
            generator.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), generator.worldSeed());
            assertThrows(IllegalArgumentException.class, () -> store.read(ChunkStatus.CARVERS, -2, 3));
            assertThrows(IllegalArgumentException.class, () -> store.write(ChunkStatus.FEATURES, features));
        }
        assertFalse(Files.exists(owned), "close removes only the repository-owned disposable directory");
        assertTrue(Files.isDirectory(directory));
    }

    @Test void wrongStageAndCorruptOrFailedIoNeverBecomeSuccessfulMisses() throws Exception {
        var fixture = fixture();
        var backing = new FailingBacking();
        var config = new PagerConfig(0, PagerConfig.defaults(LogicalChunkGenerator.WORLDGEN_VERSION).openRegionLimit(),
                PagerConfig.Durability.BATCH, LogicalChunkGenerator.WORLDGEN_VERSION);
        try (var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(),
                UUID.randomUUID(), new Pager(backing, config), null)) {
            var carvers = fixture.snapshot(new ChunkPos(0, 0), ChunkStatus.CARVERS, Blocks.STONE);
            assertThrows(IllegalArgumentException.class, () -> store.write(ChunkStatus.FEATURES, carvers));
            assertThrows(IllegalArgumentException.class, () -> store.read(ChunkStatus.LIGHT, 0, 0));
            backing.failRead = true;
            assertThrows(UncheckedIOException.class, () -> store.read(ChunkStatus.CARVERS, 0, 0));
            backing.failRead = false; backing.corrupt = true;
            assertThrows(UncheckedIOException.class, () -> store.read(ChunkStatus.CARVERS, 0, 0));
            backing.corrupt = false; backing.failWrite = true;
            assertThrows(UncheckedIOException.class, () -> store.write(ChunkStatus.CARVERS, carvers));
        }
        assertTrue(backing.closed);
    }

    @Test void registeredCleanupRetiresResourcesWithoutGcPollingAndExplicitClosePreservesIoFailure() throws Exception {
        var fixture = fixture();
        var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(), directory);
        var owned = store.directory();
        store.write(ChunkStatus.CARVERS, fixture.snapshot(new ChunkPos(0, 0), ChunkStatus.CARVERS, Blocks.STONE));
        var cleanupField = DerivedGenerationStore.class.getDeclaredField("cleanable"); cleanupField.setAccessible(true);
        ((java.lang.ref.Cleaner.Cleanable)cleanupField.get(store)).clean();
        assertFalse(Files.exists(owned), "the registered action deletes the disposable store without retaining its owner");
        assertThrows(IllegalStateException.class, () -> store.read(ChunkStatus.CARVERS, 0, 0));
        assertDoesNotThrow(store::close);

        var backing = new FailingBacking(); backing.failSync = true;
        var config = new PagerConfig(0, PagerConfig.defaults(LogicalChunkGenerator.WORLDGEN_VERSION).openRegionLimit(),
                PagerConfig.Durability.BATCH, LogicalChunkGenerator.WORLDGEN_VERSION);
        var failed = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(),
                UUID.randomUUID(), new Pager(backing, config), null);
        assertEquals("sync failure", assertThrows(IOException.class, failed::close).getMessage());
        assertTrue(backing.closed, "failed flush still closes its backing");
        assertDoesNotThrow(failed::close);
    }

    private static Fixture fixture() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var huge = ExactInteger.parse("2^(10^100)");
        var context = generator.context(new FrameState(new SimulationOrigin(new SpaceId("unbound:overworld"), huge, huge.negate()), ExactInteger.ZERO));
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return new Fixture(context, biomes, new StructureContext(null, DynamicRegistryManager.EMPTY, null));
    }

    private record Fixture(GenerationContext context, Registry<Biome> biomes, StructureContext structures) {
        GenerationChunkSnapshot snapshot(ChunkPos position, ChunkStatus status, net.minecraft.block.Block block) {
            return context.call(() -> {
                var chunk = new ProtoChunk(position, UpgradeData.NO_UPGRADE_DATA, context.generator().generationBand(), biomes, null);
                chunk.setStatus(status); chunk.setBlockState(position.getBlockPos(2, 4, 3), block.getDefaultState(), false);
                return GenerationChunkSnapshot.capture(chunk, biomes, structures);
            });
        }
    }

    private static final class FailingBacking implements ColdBacking {
        boolean failRead, failWrite, failSync, corrupt, closed;
        final Map<LogicalChunkKey, StoredChunk> values = new LinkedHashMap<>();
        @Override public Optional<StoredChunk> read(LogicalChunkKey key) throws IOException {
            if (failRead) throw new IOException("read failure");
            return corrupt ? Optional.of(new StoredChunk(new byte[]{1, 2, 3}, LogicalChunkGenerator.WORLDGEN_VERSION)) : Optional.ofNullable(values.get(key));
        }
        @Override public boolean contains(LogicalChunkKey key) { return values.containsKey(key); }
        @Override public void write(LogicalChunkKey key, byte[] payload, int version) throws IOException {
            if (failWrite) throw new IOException("write failure");
            values.put(key, new StoredChunk(payload.clone(), version));
        }
        @Override public void delete(LogicalChunkKey key) { values.remove(key); }
        @Override public void sync() throws IOException { if (failSync) throw new IOException("sync failure"); }
        @Override public void close() { closed = true; }
    }
}
