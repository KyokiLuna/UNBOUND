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
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureStart;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DerivedGenerationStoreTest {
    @TempDir Path directory;

    @Test void identicalLocalScratchSlotsInTwoExactFramesStayIndependentlyOwned() throws Exception {
        var first = fixture();
        var otherFrame = first.context().frame().moved(ExactInteger.ZERO, ExactInteger.ONE, ExactInteger.ZERO);
        var second = new Fixture(first.context().generator().context(otherFrame), first.biomes(), first.structures());
        var pos = new ChunkPos(-3, 5);
        var edited = pos.getBlockPos(2, 4, 3);
        var a = first.snapshot(pos, ChunkStatus.CARVERS, Blocks.STONE);
        var b = second.snapshot(pos, ChunkStatus.CARVERS, Blocks.DIRT);
        try (var left = new DerivedGenerationStore(first.context(), first.biomes(), first.structures(), directory);
             var right = new DerivedGenerationStore(second.context(), second.biomes(), second.structures(), directory)) {
            assertNotEquals(left.directory(), right.directory());
            left.write(ChunkStatus.CARVERS, a);
            assertNull(right.read(ChunkStatus.CARVERS, pos.x, pos.z));
            assertThrows(IllegalArgumentException.class, () -> right.write(ChunkStatus.CARVERS, a),
                    "the exact frame fence still rejects another repository's snapshot");
            right.write(ChunkStatus.CARVERS, b);
            assertTrue(left.read(ChunkStatus.CARVERS, pos.x, pos.z).instantiate().getBlockState(edited).isOf(Blocks.STONE));
            assertTrue(right.read(ChunkStatus.CARVERS, pos.x, pos.z).instantiate().getBlockState(edited).isOf(Blocks.DIRT));
            try (var leftFiles = Files.walk(left.directory()); var rightFiles = Files.walk(right.directory())) {
                var leftRoute = leftFiles.filter(path -> path.toString().endsWith(".ubr")).map(left.directory()::relativize).toList();
                var rightRoute = rightFiles.filter(path -> path.toString().endsWith(".ubr")).map(right.directory()::relativize).toList();
                assertEquals(1, leftRoute.size());
                assertEquals(leftRoute, rightRoute, "the local slot route does not hash a whole-world coordinate");
            }
        }
    }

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

    @Test void activeMergedTerrainSurvivesSharedCachePressureAndAFailedOverflowSpill() throws Exception {
        var fixture = fixture();
        var center = new ChunkPos(0, 0);
        var inside = new ChunkPos(-1, 0);
        var overflow = new ChunkPos(1, 0);
        var terrain = new LinkedHashMap<Long, GenerationChunkSnapshot>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var pos = new ChunkPos(x, z);
            terrain.put(pos.toLong(), fixture.snapshot(pos, ChunkStatus.FEATURES, Blocks.STONE));
        }
        var light = CanonicalLighting.complete(center, terrain, true);
        var kept = terrain.get(inside.toLong());
        var incoming = fixture.snapshot(overflow, ChunkStatus.FEATURES, Blocks.DIAMOND_BLOCK);
        var builds = new AtomicInteger();
        var stages = new GenerationStageWork();
        var pins = new GenerationDemandPins();
        var backing = new FailingBacking();
        var config = new PagerConfig(0, PagerConfig.defaults(LogicalChunkGenerator.WORLDGEN_VERSION).openRegionLimit(),
                PagerConfig.Durability.BATCH, LogicalChunkGenerator.WORLDGEN_VERSION);
        long budget = 128L + Math.max(light.retainedBytes(), Math.max(kept.retainedBytes(), incoming.retainedBytes()));
        try (var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(),
                     UUID.randomUUID(), new Pager(backing, config), null);
             var pin = pins.open(center.toLong())) {
            var cache = new FeatureIsolation.CompletedCache(1, budget, stages, () -> store, () -> pins);
            assertSame(kept, cache.column(inside.toLong(), () -> kept));
            assertTrue(backing.values.isEmpty(), "active MERGED admits without serializing");
            assertEquals(128L + kept.retainedBytes(), cache.retainedBytes());

            assertSame(light, cache.light(center.toLong(), () -> light));
            cache.preparePopulation(center.toLong(), fixture.context(), light, ready -> {
                assertSame(light, ready);
                return List.of(populationEntity("first LIGHT"));
            });
            assertEquals(1, cache.size());
            assertEquals(List.of(populationEntity("first LIGHT")), store.readPopulation(fixture.context(), center.x, center.z));
            assertSame(kept, cache.column(inside.toLong(), () -> { throw new AssertionError("LIGHT or POPULATION displaced MERGED"); }));

            backing.failWrite = true;
            assertThrows(UncheckedIOException.class, () -> cache.column(overflow.toLong(), () -> {
                builds.incrementAndGet();
                return incoming;
            }));
            assertEquals(0, stages.inFlightCount());
            assertNull(store.read(ChunkStatus.FEATURES, overflow.x, overflow.z));
            assertSame(kept, cache.column(inside.toLong(), () -> { throw new AssertionError("Failed spill displaced MERGED"); }));

            backing.failWrite = false;
            assertSame(incoming, cache.column(overflow.toLong(), () -> {
                builds.incrementAndGet();
                return incoming;
            }));
            var restored = cache.column(overflow.toLong(), () -> { throw new AssertionError("Overflow repeated MERGED"); });
            assertNotSame(incoming, restored, "overflow is read from committed backing");
            assertTrue(restored.instantiate().getBlockState(overflow.getBlockPos(2, 4, 3)).isOf(Blocks.DIAMOND_BLOCK));
            assertEquals(2, builds.get());
            assertEquals(1, cache.size());
            assertEquals(128L + kept.retainedBytes(), cache.retainedBytes());
            assertTrue(cache.retainedBytes() <= budget);
            assertNull(store.read(ChunkStatus.FEATURES, inside.x, inside.z));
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

    @Test void compactBiomesKeepNativePalettesHeadersAndSamplerOwnershipAcrossRealEviction() throws Exception {
        var sampling = new WorldgenSampling(0x42494f5350494c4cL);
        var huge = ExactInteger.parse("2^(10^100)");
        var context = sampling.logical.context(new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge, huge.negate()), ExactInteger.ZERO));
        var unrelated = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var biomes = allBiomes(sampling);
        Registry<Structure> registry = new SimpleRegistry<>(RegistryKeys.STRUCTURE, Lifecycle.stable());
        var temple = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var monument = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        Registry.register(registry, StructureKeys.DESERT_PYRAMID, temple); Registry.register(registry, StructureKeys.MONUMENT, monument);
        var structures = new StructureContext(null, new DynamicRegistryManager.ImmutableImpl(List.of(registry)), null);
        var nativeFactories = new AtomicInteger(); var key = ChunkPos.toLong(-3, 2);
        var source = context.call(() -> nativeBiomes(sampling, context, biomes, new ChunkPos(-3, 2)));
        var nativeSampler = source.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Native BIOMES has its sampler"); });
        source.setStructureStart(temple, new StructureStart(temple, source.getPos(), 3, new StructurePiecesList(List.of(
                new DesertTempleGenerator(Random.create(7), source.getPos().getStartX(), source.getPos().getStartZ())))));
        source.setStructureStart(monument, new StructureStart(monument, source.getPos(), 5,
                new StructurePiecesList(List.of(GenerationMonumentCloneTest.nativeBase(context, source.getPos())))));
        source.addStructureReference(temple, new ChunkPos(-5, 8).toLong()); source.addStructureReference(monument, source.getPos().toLong());
        var handoff = new GenerationRawSource.BiomeHandoff();
        var cache = new GenerationPayloadCache<Long, GenerationRawSource.Biomes>(1, 32L << 20, GenerationRawSource.Biomes::retainedBytes);
        var stages = new GenerationStageWork();
        try (var store = new DerivedGenerationStore(context, biomes, structures, directory)) {
            var first = context.call(() -> GenerationRawSource.completedBiomes(cache, stages, store, key, () -> {
                nativeFactories.incrementAndGet(); var result = new GenerationRawSource.Biomes(source, biomes, structures);
                handoff.offer(source); return result;
            }));
            assertSame(source, handoff.take());
            assertSame(nativeSampler, source.getOrCreateChunkNoiseSampler(ignored -> { throw new AssertionError("Inline native sampler was lost"); }));
            var scope = UUID.randomUUID(); var expected = first.stageNbt(scope);
            assertEquals(java.util.Set.of("format", "scope", "generator_version", "seed", "dimension", "profile", "status", "x", "z", "bottom", "height", "sections", "starts", "references"), expected.getKeys());
            var encodedSection = expected.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0);
            assertFalse(encodedSection.contains("blocks"), "the compact spill contains no empty terrain payload");
            for (String mutation : List.of("children", "valid", "references", "owner")) {
                var invalid = expected.copy(); var start = invalid.getCompound("starts").getCompound("minecraft:desert_pyramid");
                switch (mutation) {
                    case "children" -> start.put("children", new net.minecraft.nbt.NbtList());
                    case "valid" -> start.putBoolean("valid", false);
                    case "references" -> start.putInt("references", -1);
                    case "owner" -> start.putInt("x", source.getPos().x + 1);
                }
                assertThrows(IllegalArgumentException.class, () -> GenerationRawSource.Biomes.fromStageNbt(invalid, scope,
                        source.getPos(), context, biomes, structures), mutation);
            }
            // The native inline recipient can now progress independently of the published BIOMES stage.
            source.setStatus(ChunkStatus.CARVERS); source.setBlockState(source.getPos().getBlockPos(1, 70, 1), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            source.getStructureStart(temple).incrementReferences(); source.getStructureStart(temple).getChildren().get(0).translate(100, 0, 0);
            source.getStructureReferences(temple).clear();
            assertEquals(expected, first.stageNbt(scope));
            var other = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, sampling.logical.generationBand(), biomes, null);
            other.setStatus(ChunkStatus.BIOMES);
            cache.put(other.getPos().toLong(), context.call(() -> new GenerationRawSource.Biomes(other, biomes, structures)));
            assertNull(cache.get(key), "the bounded decoded cache really evicted this BIOMES owner");
            var hitHandoff = new GenerationRawSource.BiomeHandoff();
            var restored = unrelated.call(() -> GenerationRawSource.completedBiomes(cache, stages, store, key, () -> {
                nativeFactories.incrementAndGet(); hitHandoff.offer(source); throw new AssertionError("Disk BIOMES must not rerun either native stage");
            }));
            assertNull(hitHandoff.take(), "a spill hit cannot transfer a native mutable sampler");
            assertSame(context, restored.sourceContext()); assertEquals(expected, restored.stageNbt(scope));
            var firstClone = unrelated.call(restored::instantiate); var secondClone = restored.instantiate();
            assertSame(ChunkStatus.BIOMES, firstClone.getStatus());
            for (int i = 0; i < firstClone.countVerticalSections(); i++) {
                assertTrue(firstClone.getSection(i).isEmpty());
                for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++)
                    assertEquals(firstClone.getSection(i).getBiome(x, y, z), secondClone.getSection(i).getBiome(x, y, z));
            }
            assertNull(firstClone.getOrCreateChunkNoiseSampler(ignored -> null), "only the newly built inline owner retains its CNS");
            firstClone.getStructureStart(temple).incrementReferences(); firstClone.getStructureStart(temple).getChildren().get(0).translate(200, 0, 0);
            firstClone.getStructureReferences(temple).clear();
            @SuppressWarnings("unchecked") var palette = (PalettedContainer<RegistryEntry<Biome>>)firstClone.getSection(0).getBiomeContainer();
            palette.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.THE_VOID));
            assertEquals(3, secondClone.getStructureStart(temple).getReferences()); assertEquals(1, secondClone.getStructureReferences(temple).size());
            assertEquals(expected, restored.stageNbt(scope));
            assertEquals(expected, store.readBiomes(-3, 2).stageNbt(scope)); assertEquals(1, nativeFactories.get());
            assertEquals(0, store.warmBytes()); assertTrue(cache.retainedBytes() <= 32L << 20); assertEquals(0, stages.inFlightCount());
            var foreign = sampling.logical.context(context.frame().moved(java.math.BigInteger.ONE, java.math.BigInteger.ZERO, java.math.BigInteger.ZERO));
            other.setStatus(ChunkStatus.BIOMES);
            var wrongOwner = foreign.call(() -> new GenerationRawSource.Biomes(other, biomes, structures));
            assertThrows(IllegalArgumentException.class, () -> store.writeBiomes(wrongOwner));
            sampling.logical.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
            assertThrows(IllegalArgumentException.class, () -> store.readBiomes(-3, 2));
            assertThrows(IllegalArgumentException.class, () -> store.writeBiomes(restored));
        }
    }

    @Test void compactBiomesRejectMalformedPayloadsAndNeverPublishFailedIoAsACompletedStage() throws Exception {
        var fixture = fixture(); var backing = new FailingBacking();
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        Registry.register(fixture.biomes(), BiomeKeys.DESERT, lookup.getOrThrow(BiomeKeys.DESERT).value());
        Registry.register(fixture.biomes(), BiomeKeys.FOREST, lookup.getOrThrow(BiomeKeys.FOREST).value());
        var config = new PagerConfig(0, PagerConfig.defaults(LogicalChunkGenerator.WORLDGEN_VERSION).openRegionLimit(),
                PagerConfig.Durability.BATCH, LogicalChunkGenerator.WORLDGEN_VERSION);
        var source = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, fixture.context().generator().generationBand(), fixture.biomes(), null);
        source.setStatus(ChunkStatus.BIOMES);
        @SuppressWarnings("unchecked") var palette = (PalettedContainer<RegistryEntry<Biome>>)source.getSection(0).getBiomeContainer();
        palette.swapUnsafe(0, 0, 0, fixture.biomes().entryOf(BiomeKeys.DESERT));
        palette.swapUnsafe(1, 0, 0, fixture.biomes().entryOf(BiomeKeys.FOREST));
        var captured = fixture.context().call(() -> new GenerationRawSource.Biomes(source, fixture.biomes(), fixture.structures()));
        var cache = new GenerationPayloadCache<Long, GenerationRawSource.Biomes>(1, 32L << 20, GenerationRawSource.Biomes::retainedBytes);
        var stages = new GenerationStageWork(); var factories = new AtomicInteger();
        try (var store = new DerivedGenerationStore(fixture.context(), fixture.biomes(), fixture.structures(), UUID.randomUUID(), new Pager(backing, config), null)) {
            backing.failWrite = true;
            assertThrows(UncheckedIOException.class, () -> GenerationRawSource.completedBiomes(cache, stages, store, 0L, () -> { factories.incrementAndGet(); return captured; }));
            assertNull(cache.get(0L), "failed spill must not publish completed BIOMES into the decoded cache");
            assertEquals(0, stages.inFlightCount()); backing.failWrite = false;
            assertSame(captured, GenerationRawSource.completedBiomes(cache, stages, store, 0L, () -> { factories.incrementAndGet(); return captured; }));
            assertEquals(2, factories.get());
            var key = backing.values.keySet().iterator().next(); var original = backing.values.get(key);
            NbtCompound envelope;
            try (var input = new DataInputStream(new ByteArrayInputStream(original.payload()))) { envelope = NbtIo.read(input); }
            for (String mutation : List.of("scope", "status", "sections", "palette", "palette_index", "references")) {
                var malformed = envelope.copy();
                switch (mutation) {
                    case "scope" -> malformed.putUuid("scope", UUID.randomUUID());
                    case "status" -> malformed.putString("status", ChunkStatus.CARVERS.toString());
                    case "sections" -> malformed.getList("sections", NbtElement.COMPOUND_TYPE).remove(0);
                    case "palette" -> malformed.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0).remove("palette");
                    case "palette_index" -> {
                        var encodedPalette = malformed.getList("sections", NbtElement.COMPOUND_TYPE).getCompound(0);
                        assertEquals(3, encodedPalette.getList("palette", NbtElement.STRING_TYPE).size());
                        var storage = encodedPalette.getLongArray("data").clone(); storage[0] = (storage[0] & ~3L) | 3L;
                        encodedPalette.putLongArray("data", storage);
                    }
                    case "references" -> malformed.remove("references");
                }
                try (var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes)) {
                    NbtIo.write(malformed, output); output.flush(); backing.values.put(key, new StoredChunk(bytes.toByteArray(), original.worldgenVersion()));
                }
                var failedCache = new GenerationPayloadCache<Long, GenerationRawSource.Biomes>(1, 32L << 20, GenerationRawSource.Biomes::retainedBytes);
                assertThrows(RuntimeException.class, () -> GenerationRawSource.completedBiomes(failedCache, stages, store, 0L,
                        () -> { throw new AssertionError("Corrupt BIOMES is never a successful miss"); }), mutation);
                assertNull(failedCache.get(0L)); assertEquals(0, stages.inFlightCount());
            }
            backing.values.put(key, original); backing.failRead = true;
            assertThrows(UncheckedIOException.class, () -> store.readBiomes(0, 0));
            backing.failRead = false; backing.corrupt = true;
            assertThrows(UncheckedIOException.class, () -> store.readBiomes(0, 0));
        }
    }

    private static Registry<Biome> allBiomes(WorldgenSampling sampling) {
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        return biomes;
    }

    private static ProtoChunk nativeBiomes(WorldgenSampling sampling, GenerationContext context, Registry<Biome> biomes, ChunkPos pos) {
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, sampling.logical.generationBand(), biomes, null);
        var access = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos at, java.util.function.Predicate<Structure> predicate) { return List.of(); }
        };
        var nativeGenerator = new NoiseChunkGenerator(sampling.logical.getBiomeSource(), sampling.logical.settings());
        context.withPhysicalY(() -> GenerationRawSource.isolated(() -> nativeGenerator.populateBiomes(Runnable::run,
                sampling.logical.noise(context), Blender.getNoBlending(), access, chunk).join()));
        chunk.setStatus(ChunkStatus.BIOMES); return chunk;
    }

    private static NbtCompound populationEntity(String name) {
        var data = new NbtCompound(); data.putString("name", name);
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.put("data", data);
        return entity;
    }

    @Test void transferredCarversNormalizeCountersAndKeepLaterOwnersIndependent() {
        var fixture = fixture();
        var context = fixture.context();
        var biomes = fixture.biomes();
        var desert = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.DESERT).value();
        Registry.register(biomes, BiomeKeys.DESERT, desert);
        var pos = new ChunkPos(-2, 3);
        var builder = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, context.generator().generationBand(), biomes, null);
        builder.setStatus(ChunkStatus.BIOMES);
        var retainedBiomes = context.call(() -> new GenerationRawSource.Biomes(builder, biomes, fixture.structures()));
        var scope = UUID.randomUUID();
        var biomeRecord = retainedBiomes.stageNbt(scope);
        var waterPos = pos.getBlockPos(2, 4, 3);
        var lavaPos = waterPos.up(16);
        int waterSection = builder.getSectionIndex(waterPos.getY());
        int lavaSection = builder.getSectionIndex(lavaPos.getY());
        var water = Fluids.FLOWING_WATER.getDefaultState().getBlockState();
        var lava = Fluids.LAVA.getDefaultState().getBlockState();
        assertFalse(water.getFluidState().hasRandomTicks());
        assertTrue(lava.getFluidState().hasRandomTicks());
        builder.setStatus(ChunkStatus.SURFACE);
        builder.setBlockState(waterPos, water, false);
        builder.setBlockState(lavaPos, lava, false);
        builder.setStatus(ChunkStatus.CARVERS);

        var waterPalette = builder.getSection(waterSection).getBlockStateContainer();
        var lavaPalette = builder.getSection(lavaSection).getBlockStateContainer();
        @SuppressWarnings("unchecked")
        var biomePalette = (PalettedContainer<RegistryEntry<Biome>>)builder.getSection(waterSection).getBiomeContainer();
        biomePalette.swapUnsafe(1, 1, 1, biomes.entryOf(BiomeKeys.DESERT));
        assertTrue(builder.getSection(waterSection).hasRandomFluidTicks(),
                "the incrementally populated builder counts even nonrandom flowing fluids");
        var expected = context.call(() -> GenerationChunkSnapshot.capture(builder, biomes, fixture.structures()));
        var handedOff = context.call(() -> GenerationChunkSnapshot.transferOwnedCarvers(builder, biomes, fixture.structures()));
        assertNotNull(handedOff);
        assertNull(builder.getSectionArray()[waterSection], "the consumed builder retains no transferred palette access");
        var normalized = handedOff.lightingView();
        assertSame(waterPalette, normalized.getSection(waterSection).getBlockStateContainer());
        assertSame(lavaPalette, normalized.getSection(lavaSection).getBlockStateContainer());
        assertSame(biomePalette, normalized.getSection(waterSection).getBiomeContainer());
        assertFalse(normalized.getSection(waterSection).hasRandomFluidTicks(),
                "transferred sections use the same normalized counters as copied snapshots");
        assertTrue(normalized.getSection(lavaSection).hasRandomFluidTicks());
        var control = expected.lightingView();
        assertArrayEquals(sectionPacket(control.getSection(waterSection)), sectionPacket(normalized.getSection(waterSection)));
        assertArrayEquals(sectionPacket(control.getSection(lavaSection)), sectionPacket(normalized.getSection(lavaSection)));
        var rawRecord = expected.stageNbt(scope);
        assertEquals(rawRecord, handedOff.stageNbt(scope));
        assertEquals(biomeRecord, retainedBiomes.stageNbt(scope));
        assertEquals(biomes.entryOf(BiomeKeys.PLAINS), retainedBiomes.instantiate().getSection(waterSection).getBiome(1, 1, 1));

        var recipe = handedOff.featureView();
        var writes = new GenerationWrites();
        writes.register(recipe);
        writes.call(() -> recipe.setBlockState(waterPos, Blocks.IRON_ORE.getDefaultState(), false));
        assertEquals(Blocks.IRON_ORE.getDefaultState(), writes.intents(pos.toLong()).get(waterPos));
        assertEquals(water, handedOff.blockState(waterPos));
        assertEquals(rawRecord, handedOff.stageNbt(scope));

        var exposed = expected.featureView();
        assertNull(GenerationChunkSnapshot.transferOwnedCarvers(exposed, biomes, fixture.structures()),
                "feature sections may have escaped and must use the ordinary independent capture");
        var copied = context.call(() -> GenerationChunkSnapshot.capture(exposed, biomes, fixture.structures()));
        exposed.setBlockState(waterPos, Blocks.GOLD_BLOCK.getDefaultState(), false);
        assertEquals(water, copied.blockState(waterPos));
    }

    private static byte[] sectionPacket(ChunkSection section) {
        var packet = new PacketByteBuf(Unpooled.buffer());
        try {
            section.toPacket(packet);
            return ByteBufUtil.getBytes(packet);
        } finally { packet.release(); }
    }

    @Test void bothStagesSurviveRealCacheEvictionWithoutRetainingWarmBytes() throws Exception {
        var fixture = fixture();
        var generator = fixture.context().generator();
        var raw = new GenerationPayloadCache<Long, GenerationChunkSnapshot>(1, 1L << 20, GenerationChunkSnapshot::retainedBytes);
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
