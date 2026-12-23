package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.CheckerboardGrid;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.CheckerboardBiomeSource;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.structure.Structure;
import org.junit.jupiter.api.Test;

class CheckerboardGenerationTest {
    private static final SpaceId SPACE = new SpaceId("foreign:alternating");
    private static final int QUARTS = FrameConstants.SECTOR_BLOCKS / 4;
    // Resolve keys only after the test has bootstrapped Minecraft in this worker.
    private static List<net.minecraft.registry.RegistryKey<Biome>> biomeOrder() {
        return List.of(BiomeKeys.PLAINS, BiomeKeys.DESERT, BiomeKeys.PLAINS, BiomeKeys.TAIGA, BiomeKeys.SAVANNA);
    }

    @Test void allScalesMatchTheRealSourceAndIndependentSignedCellsAcrossBothFrameEdges() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var order = biomeOrder();
        var entries = RegistryEntryList.of(order.stream().map(lookup::getOrThrow).toList());
        var far = BigInteger.TEN.pow(180).add(BigInteger.valueOf(7));
        for (int scale = 0; scale <= 62; scale++) {
            var nativeSource = new CheckerboardBiomeSource(entries, scale);
            for (var x : List.of(BigInteger.ZERO, far, far.negate())) {
                var z = x.multiply(BigInteger.TWO).subtract(BigInteger.ONE);
                var grid = new CheckerboardGrid(new SimulationOrigin(SPACE, x, z), scale, order.size());
                var shifted = new CheckerboardGrid(new SimulationOrigin(SPACE, x.add(BigInteger.ONE),
                        z.subtract(BigInteger.ONE)), scale, order.size());
                for (int qx : new int[]{-QUARTS - 1, -1, 0, 1, QUARTS - 1, QUARTS, QUARTS + 1}) {
                    for (int qz : new int[]{-QUARTS, -17, -1, 0, 1, 17, QUARTS}) {
                        int i = grid.index(qx, qz);
                        assertEquals(i, shifted.index(qx - QUARTS, qz + QUARTS));
                        int shift = (scale + 2) % 32;
                        var a = x.multiply(BigInteger.valueOf(QUARTS)).add(BigInteger.valueOf(qx)).shiftRight(shift);
                        var b = z.multiply(BigInteger.valueOf(QUARTS)).add(BigInteger.valueOf(qz)).shiftRight(shift);
                        assertEquals(a.add(b).mod(BigInteger.valueOf(order.size())).intValueExact(), i);
                        if (x.signum() == 0) assertSame(entries.get(i), nativeSource.getBiome(qx, 0, qz - QUARTS, null));
                    }
                }
            }
        }
    }

    @Test void oldPoliciesStayUnchangedAndConflictingOrUnknownVersionsFail() {
        var ops = RegistryOps.of(JsonOps.INSTANCE, WorldgenSampling.registries());
        var json = JsonParser.parseString("""
                {"biome_source":{"type":"minecraft:checkerboard","scale":2,
                "biomes":["minecraft:plains","minecraft:desert"]},"settings":"minecraft:overworld"}
                """).getAsJsonObject();
        var legacy = LogicalChunkGenerator.CODEC.parse(ops, json).result().orElseThrow();
        assertEquals(CheckerboardBiomeSource.class, legacy.getBiomeSource().getClass());
        assertFalse(legacy.authoredExtensionBiomes());
        assertFalse(LogicalChunkGenerator.CODEC.encodeStart(ops, legacy).result().orElseThrow()
                .getAsJsonObject().has("checkerboard_generation"));
        json.addProperty("checkerboard_generation", "unknown");
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
        json.addProperty("checkerboard_generation", "quart_v1");
        json.addProperty("extension_generation", "fixed_v1");
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
        json.remove("extension_generation");
        json.addProperty("settings", "minecraft:amplified");
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
        json.addProperty("settings", "minecraft:overworld");
        json.add("biome_source", JsonParser.parseString("""
                {"type":"minecraft:fixed","biome":"minecraft:plains"}
                """));
        assertTrue(LogicalChunkGenerator.CODEC.parse(ops, json).error().isPresent());
    }

    @Test void reloadDetectsDeletedTagsEvenWhenMinecraftRetainsTheNamedList() {
        var lookup = WorldgenSampling.registries();
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        for (var key : List.of(BiomeKeys.PLAINS, BiomeKeys.DESERT))
            Registry.register(registry, key, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(key).value());
        registry.freeze();
        var tag = net.minecraft.registry.tag.TagKey.of(RegistryKeys.BIOME, new net.minecraft.util.Identifier("foreign:cells"));
        var entries = registry.getOrCreateEntryList(tag);
        var a = registry.entryOf(BiomeKeys.PLAINS);
        var b = registry.entryOf(BiomeKeys.DESERT);
        registry.populateTags(java.util.Map.of(tag, List.of(a, b)));
        var source = new CheckerboardBiomeSource(entries, 0);
        assertNull(LogicalCheckerboardSource.snapshot(source, false), "explicit quart_v1 requires a direct list");
        var board = LogicalCheckerboardSource.snapshot(source, true);
        assertNotNull(board);
        assertFalse(board.tagChanged());
        registry.populateTags(java.util.Map.of(tag, List.of(b, a)));
        assertTrue(board.tagChanged());
        registry.populateTags(java.util.Map.of(tag, List.of(a, b)));
        assertFalse(board.tagChanged());
        registry.populateTags(java.util.Map.of());
        assertEquals(2, entries.size(), "a missing tag can leave a stale forward list");
        assertFalse(a.isIn(tag));
        assertTrue(board.tagChanged());
        assertNull(LogicalCheckerboardSource.snapshot(source, true), "late enrollment cannot take a deleted tag");
    }

    @Test void unequalCompactOriginsMatchAnIndependentPeriodAndNeverUseTheLocalPattern() {
        var p = ExactInteger.parse("10^(10^100)");
        var q = ExactInteger.parse("2^(10^100)");
        var remote = new SimulationOrigin(SPACE, p, q.negate());
        var extent = BigInteger.TEN.pow(100);
        for (int scale : new int[]{0, 13, 14, 29, 30, 62}) {
            var grid = new CheckerboardGrid(remote, scale, 7);
            int shift = (scale + 2) % 32;
            var period = BigInteger.valueOf(7).shiftLeft(shift);
            var x = BigInteger.TEN.modPow(extent, period).multiply(BigInteger.valueOf(QUARTS));
            var z = BigInteger.TWO.modPow(extent, period).multiply(BigInteger.valueOf(-QUARTS));
            for (int local : new int[]{-1, 0, 1, QUARTS}) {
                var expected = x.add(BigInteger.valueOf(local)).shiftRight(shift)
                        .add(z.subtract(BigInteger.ONE).shiftRight(shift)).mod(BigInteger.valueOf(7));
                assertEquals(expected.intValueExact(), grid.index(local, -1));
            }
        }
    }

    private static LogicalChunkGenerator generator(String settings) {
        var lookup = WorldgenSampling.registries();
        var ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
        var json = JsonParser.parseString("""
                {"biome_source":{"type":"minecraft:checkerboard","scale":0,
                "biomes":["minecraft:plains","minecraft:desert","minecraft:plains","minecraft:taiga","minecraft:savanna"]},
                "logical_dimension":"foreign:alternating","checkerboard_generation":"quart_v1",
                "feature_merge":"ore_hosts_v1","coordinate_identity":"compact_numeric"}
                """).getAsJsonObject();
        json.addProperty("settings", "minecraft:" + settings);
        var selected = LogicalChunkGenerator.CODEC.parse(ops, json).getOrThrow(false, fail -> {});
        var encoded = LogicalChunkGenerator.CODEC.encodeStart(ops, selected).getOrThrow(false, fail -> {}).getAsJsonObject();
        assertEquals(json.get("biome_source"), encoded.get("biome_source"));
        assertEquals(json.get("checkerboard_generation"), encoded.get("checkerboard_generation"));
        var result = LogicalChunkGenerator.CODEC.parse(ops, encoded).result().orElseThrow();
        result.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 154);
        return result;
    }

    @Test void nativeWorkerDeepPaletteQueriesAndOreGeometryShareOneFrame() {
        var lookup = WorldgenSampling.registries();
        var order = biomeOrder();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries().forEach(entry ->
                Registry.register(biomes, entry.registryKey(), entry.value()));
        var structures = new StructureAccessor(null, null, null) {
            @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) { return List.of(); }
        };
        for (var settings : List.of("overworld", "large_biomes", "nether")) {
            var generator = generator(settings);
            assertEquals(order.stream().distinct().toList(), generator.extensionBiomes(biomes).stream()
                    .map(b -> b.getKey().orElseThrow()).toList());
            var base = ExactInteger.parse("10^(10^100)");
            var origin = new SimulationOrigin(SPACE, base.add(ExactInteger.ONE), base.negate());
            var context = generator.context(new FrameState(origin, ExactInteger.ZERO));
            var nativeGenerator = new NoiseChunkGenerator(generator.getBiomeSource(), generator.settings());
            var pos = new ChunkPos(-1, 0);
            var source = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, generator.generationBand(), biomes, null);
            var future = context.call(() -> nativeGenerator.populateBiomes(Runnable::run, generator.noise(context),
                    Blender.getNoBlending(), structures, source));
            var elsewhere = generator.context(FrameState.zero(SPACE));
            assertNotSame(context, elsewhere);
            future.join();
            source.setStatus(ChunkStatus.BIOMES);
            var deep = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-256, 64), biomes, null);
            VerticalTerrainGeneration.populateBiomes(context, deep, biomes, null);
            deep.setStatus(ChunkStatus.BIOMES);
            var geometry = new VerticalTerrainGeneration.OreGeometry(context, biomes, -16, -256, 0, -192);
            var query = new LogicalBiomeQueries(context, biomes);
            for (int x = -4; x < 0; x++) for (int z = 0; z < 4; z++) {
                // scale 0 has exactly one cell per chunk. Opposite huge sector terms cancel.
                var wanted = order.get(Math.floorMod(FrameConstants.SECTOR_CHUNKS - 1, order.size()));
                assertTrue(source.getBiomeForNoiseGen(x, 8, z).matchesKey(wanted));
                assertTrue(query.sample(x, 8, z).matchesKey(wanted));
                assertTrue(query.sample(x, -60, z).matchesKey(wanted));
                assertTrue(deep.getBiomeForNoiseGen(x, -60, z).matchesKey(wanted));
                assertTrue(geometry.biome(x * 4, -240, z * 4).matchesKey(wanted));
            }
            assertNull(GenerationContext.current());
        }
    }
}
