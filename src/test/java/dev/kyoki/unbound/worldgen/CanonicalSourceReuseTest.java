package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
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

class CanonicalSourceReuseTest {
    @Test void overlappingConsumersShareOneInFlightMergedColumn() throws Exception {
        var terrain = fixture().terrain();
        var column = terrain.get(0L); var unrelated = terrain.get(ChunkPos.toLong(1, 0));
        var cache = new FeatureIsolation.CompletedCache(32, 32L << 20);
        var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var secondEntered = new CountDownLatch(1); var secondBuild = new CountDownLatch(1);
        var builds = new AtomicInteger();
        var workers = Executors.newFixedThreadPool(3);
        try {
            var first = CompletableFuture.supplyAsync(() -> cache.column(0L, () -> {
                builds.incrementAndGet(); started.countDown(); await(release); return column;
            }), workers);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            var second = CompletableFuture.supplyAsync(() -> {
                secondEntered.countDown();
                return cache.column(0L, () -> { builds.incrementAndGet(); secondBuild.countDown(); return column; });
            }, workers);
            assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
            var other = CompletableFuture.supplyAsync(() -> cache.column(ChunkPos.toLong(1, 0), () -> unrelated), workers);
            assertSame(unrelated, other.get(5, TimeUnit.SECONDS), "an unrelated merged column progresses while the first is incomplete");
            boolean repeated = secondBuild.await(1, TimeUnit.SECONDS);
            release.countDown();
            assertSame(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS));
            assertFalse(repeated, "overlapping consumers must await the existing merged-column computation");
            assertEquals(1, builds.get());
            assertTrue(cache.retainedBytes() <= 32L << 20);
        } finally {
            release.countDown(); workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void completedLightIsReusedWithPrivatePopulationRecipientsAndExactNativeHalos() {
        var fixture = fixture();
        var center = new ChunkPos(0, 0);
        var oracle = CanonicalLighting.solveProvider(center, fixture.geometry(), true);
        var builds = new AtomicInteger();
        var cache = new FeatureIsolation.CompletedCache(32, 32L << 20);
        var completed = cache.light(center.toLong(), () -> {
            builds.incrementAndGet();
            return CanonicalLighting.complete(center, fixture.terrain(), true);
        });
        assertSame(completed, cache.light(center.toLong(), () -> { throw new AssertionError("SPAWN repeated the source LIGHT solve"); }));
        assertEquals(1, builds.get());
        assertTrue(cache.retainedBytes() <= 32L << 20);
        assertFalse(completed.populationLighting().hasUpdates(), "retained native storage contains completed imports only");
        assertTrue(oracle.get(LightType.BLOCK).getLightLevel(new BlockPos(15, 28, 8)) > 0);
        assertTrue(oracle.get(LightType.SKY).getLightLevel(new BlockPos(0, 47, 8)) < 15, "the roof creates nonuniform native SKY");

        var at = new BlockPos.Mutable();
        for (int z = -32; z < 48; z++) for (int x = -32; x < 48; x++) for (int y = -17; y < 81; y++) {
            at.set(x, y, z);
            for (LightType type : LightType.values())
                assertEquals(oracle.get(type).getLightLevel(at), completed.populationLighting().get(type).getLightLevel(at),
                        () -> type + " retained native light at " + at);
        }
        for (int y = -16; y < 80; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            for (LightType type : LightType.values()) {
                at.set(x, y, z);
                assertEquals(oracle.get(type).getLightLevel(at), completed.projection().light(type, x, y, z));
            }

        var first = completed.populationTerrain(); var second = completed.populationTerrain();
        var emitter = new BlockPos(18, 28, 8);
        first.get(ChunkPos.toLong(1, 0)).setBlockState(emitter, Blocks.AIR.getDefaultState(), false);
        first.get(center.toLong()).getEntities().get(0).putString("fixture", "changed population recipient");
        fixture.geometry().get(ChunkPos.toLong(1, 0)).setBlockState(emitter, Blocks.STONE.getDefaultState(), false);
        assertTrue(second.get(ChunkPos.toLong(1, 0)).getBlockState(emitter).isOf(Blocks.GLOWSTONE));
        assertEquals("completed feature entity", second.get(center.toLong()).getEntities().get(0).getString("fixture"));
        assertEquals(15, completed.populationLighting().get(LightType.BLOCK).getLightLevel(emitter));
        assertTrue(completed.populationTerrain().get(ChunkPos.toLong(1, 0)).getBlockState(emitter).isOf(Blocks.GLOWSTONE));
    }

    @Test void nativePopulationGeometryReadsCopyNoSectionsAndFirstWriteKeepsOtherRecipientsPrivate() throws Exception {
        var fixture = fixture(); var center = new ChunkPos(0, 0);
        var completed = CanonicalLighting.complete(center, fixture.terrain(), true);
        var first = completed.populationTerrain(); var second = completed.populationTerrain();
        var mutable = GenerationFeatureSection.class.getDeclaredField("mutable"); mutable.setAccessible(true);
        for (var entry : first.entrySet()) {
            var view = entry.getValue(); var original = fixture.geometry().get(entry.getKey());
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                assertEquals(original.sampleHeightmap(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, x, z),
                        view.sampleHeightmap(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, x, z));
                for (int y : new int[]{0, 28, 48, 63}) {
                    var at = new BlockPos(view.getPos().getStartX() + x, y, view.getPos().getStartZ() + z);
                    assertSame(original.getBlockState(at), view.getBlockState(at));
                    assertSame(original.getFluidState(at), view.getFluidState(at));
                    assertEquals(original.getBiomeForNoiseGen(Math.floorDiv(at.getX(), 4), y / 4, Math.floorDiv(at.getZ(), 4)),
                            view.getBiomeForNoiseGen(Math.floorDiv(at.getX(), 4), y / 4, Math.floorDiv(at.getZ(), 4)));
                }
            }
            for (var section : view.getSectionArray()) {
                assertInstanceOf(GenerationFeatureSection.class, section);
                assertNull(mutable.get(section), "actual native population reads must not clone a completed terrain section");
            }
        }
        var emitter = new BlockPos(18, 28, 8); long key = ChunkPos.toLong(1, 0);
        first.get(key).setBlockState(emitter, Blocks.AIR.getDefaultState(), false);
        assertNotNull(mutable.get(first.get(key).getSection(first.get(key).getSectionIndex(emitter.getY()))));
        assertTrue(second.get(key).getBlockState(emitter).isOf(Blocks.GLOWSTONE));
        assertTrue(completed.populationTerrain().get(key).getBlockState(emitter).isOf(Blocks.GLOWSTONE));
        assertEquals(15, completed.populationLighting().get(LightType.BLOCK).getLightLevel(emitter));
    }

    @Test void oneByteBudgetCoversBothCompletedStageKindsAndOversizedResultsDoNotEvictHotColumns() {
        var fixture = fixture(); var center = new ChunkPos(0, 0);
        var completed = CanonicalLighting.complete(center, fixture.terrain(), true);
        var column = fixture.terrain().get(center.toLong());
        long budget = 128 + column.retainedBytes();
        assertTrue(completed.retainedBytes() > budget);
        var tiny = new FeatureIsolation.CompletedCache(32, budget);
        assertSame(column, tiny.column(center.toLong(), () -> column));
        assertSame(completed, tiny.light(center.toLong(), () -> completed));
        assertSame(column, tiny.column(center.toLong(), () -> { throw new AssertionError("oversized light evicted a hot column"); }));
        assertEquals(1, tiny.size()); assertEquals(budget, tiny.retainedBytes());

        var one = new FeatureIsolation.CompletedCache(32, 128 + completed.retainedBytes());
        var solves = new AtomicInteger();
        java.util.function.Supplier<CanonicalLighting.Completed> solve = () -> {
            solves.incrementAndGet(); return CanonicalLighting.complete(center, fixture.terrain(), true);
        };
        one.light(center.toLong(), solve);
        one.column(center.toLong(), () -> column);
        assertEquals(1, one.size(), "adding a different stage respects the same byte budget");
        var rebuilt = one.light(center.toLong(), solve);
        assertEquals(2, solves.get(), "eviction recomputes rather than retaining an unbounded light map");
        for (LightType type : LightType.values()) for (int y = 0; y < 64; y++) {
            var at = new BlockPos(8, y, 8);
            assertEquals(completed.populationLighting().get(type).getLightLevel(at), rebuilt.populationLighting().get(type).getLightLevel(at));
        }
        assertTrue(one.retainedBytes() <= 128 + completed.retainedBytes());
    }

    @Test void completedPopulationSingleFlightsAndEveryRecipientOwnsDeepEntityCopies() throws Exception {
        var cache = new FeatureIsolation.CompletedCache(32, 32L << 20);
        var entity = populationEntity("first");
        var generated = new ArrayList<>(List.of(entity, populationEntity("second")));
        var builds = new AtomicInteger();
        var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var secondEntered = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        long key = ChunkPos.toLong(-7, 9);
        try {
            var first = CompletableFuture.supplyAsync(() -> cache.population(key, () -> {
                builds.incrementAndGet(); started.countDown(); await(release); return generated;
            }), workers);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            var second = CompletableFuture.supplyAsync(() -> {
                secondEntered.countDown();
                return cache.population(key, () -> { builds.incrementAndGet(); return generated; });
            }, workers);
            assertTrue(secondEntered.await(5, TimeUnit.SECONDS));
            release.countDown();
            var recipient = first.get(5, TimeUnit.SECONDS);
            var other = second.get(5, TimeUnit.SECONDS);
            assertEquals(1, builds.get());
            assertNotSame(recipient, other); assertNotSame(recipient.get(0), other.get(0));
            assertEquals(List.of("first", "second"), recipient.stream().map(nbt -> nbt.getCompound("data").getString("name")).toList());
            entity.getCompound("data").putString("name", "changed producer");
            generated.clear();
            recipient.get(0).getCompound("data").putString("name", "changed recipient");
            assertThrows(UnsupportedOperationException.class, () -> recipient.add(new NbtCompound()));
            var retained = cache.population(key, () -> { throw new AssertionError("completed population repeated"); });
            assertEquals("first", retained.get(0).getCompound("data").getString("name"));
            assertEquals("first", other.get(0).getCompound("data").getString("name"));
            other.get(1).getCompound("data").putString("name", "changed second recipient");
            assertEquals("second", retained.get(1).getCompound("data").getString("name"));
            assertTrue(cache.retainedBytes() <= 32L << 20);
        } finally {
            release.countDown(); workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test void completedPopulationKeysRemainSeparateFromTerrainLightAndOtherSourceOwners() {
        var fixture = fixture();
        long key = new ChunkPos(0, 0).toLong();
        var cache = new FeatureIsolation.CompletedCache(32, 32L << 20);
        var builds = new AtomicInteger();
        var population = cache.population(key, () -> {
            builds.incrementAndGet();
            var completed = cache.light(key, () -> {
                assertSame(fixture.terrain().get(key), cache.column(key, () -> fixture.terrain().get(key)));
                return CanonicalLighting.complete(new ChunkPos(0, 0), fixture.terrain(), true);
            });
            assertEquals(new ChunkPos(0, 0), completed.center());
            return List.of(populationEntity("first source"));
        });
        assertEquals("first source", population.get(0).getCompound("data").getString("name"));
        assertEquals(3, cache.size(), "MERGED, LIGHT and POPULATION at the same column have independent keys");
        assertSame(fixture.terrain().get(key), cache.column(key, () -> { throw new AssertionError("lost merged stage"); }));
        cache.light(key, () -> { throw new AssertionError("lost LIGHT stage"); });
        cache.population(key, () -> { throw new AssertionError("lost POPULATION stage"); });
        assertEquals(1, builds.get());

        var otherSource = new FeatureIsolation.CompletedCache(32, 32L << 20);
        var other = otherSource.population(key, () -> List.of(populationEntity("other source")));
        assertEquals("other source", other.get(0).getCompound("data").getString("name"));
        assertEquals("first source", cache.population(key, () -> { throw new AssertionError(); }).get(0).getCompound("data").getString("name"));
    }

    @Test void completedPopulationSharesTheByteBudgetAndOversizedEntitiesBypassRetention() {
        var small = List.of(populationEntity("same footprint"));
        var measured = new FeatureIsolation.CompletedCache(32, 32L << 20);
        measured.population(0, () -> small);
        long onePopulation = measured.retainedBytes();
        assertTrue(onePopulation > 128, "the entity payload and cache entry are byte accounted");
        var cache = new FeatureIsolation.CompletedCache(32, onePopulation);
        var builds = new AtomicInteger();
        java.util.function.Supplier<List<NbtCompound>> build = () -> { builds.incrementAndGet(); return small; };
        cache.population(0, build);
        cache.population(1, build);
        assertEquals(1, cache.size()); assertEquals(onePopulation, cache.retainedBytes());
        cache.population(0, build);
        assertEquals(3, builds.get(), "an evicted population is regenerated rather than retained outside the byte budget");

        var oversized = populationEntity("large");
        oversized.putByteArray("payload", new byte[(int)onePopulation]);
        var largeBuilds = new AtomicInteger();
        java.util.function.Supplier<List<NbtCompound>> large = () -> { largeBuilds.incrementAndGet(); return List.of(oversized); };
        var first = cache.population(2, large);
        first.get(0).getByteArray("payload")[0] = 1;
        var second = cache.population(2, large);
        assertEquals(2, largeBuilds.get());
        assertEquals(0, second.get(0).getByteArray("payload")[0]);
        cache.population(0, () -> { throw new AssertionError("oversized population evicted a hot population"); });
        assertEquals(1, cache.size()); assertEquals(onePopulation, cache.retainedBytes());
    }

    private static NbtCompound populationEntity(String name) {
        var data = new NbtCompound(); data.putString("name", name);
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.put("data", data);
        return entity;
    }

    private record Fixture(Map<Long, ProtoChunk> geometry, Map<Long, GenerationChunkSnapshot> terrain) { }

    private static void await(CountDownLatch latch) {
        try { if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Timed out awaiting test worker"); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
    }

    private static Fixture fixture() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> geometry = new LinkedHashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var chunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 64), biomes, null);
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                chunk.setBlockState(new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
                if (x != -1 || dx != 15 || dz != 8)
                    chunk.setBlockState(new BlockPos(x * 16 + dx, 48, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
            }
            chunk.setStatus(ChunkStatus.FEATURES); geometry.put(chunk.getPos().toLong(), chunk);
        }
        geometry.get(ChunkPos.toLong(1, 0)).setBlockState(new BlockPos(18, 28, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.putString("fixture", "completed feature entity");
        geometry.get(0L).addEntity(entity);
        Map<Long, GenerationChunkSnapshot> terrain = new LinkedHashMap<>();
        geometry.forEach((key, chunk) -> terrain.put(key, GenerationChunkSnapshot.capture(chunk, biomes,
                new StructureContext(null, DynamicRegistryManager.EMPTY, null))));
        return new Fixture(geometry, terrain);
    }
}
