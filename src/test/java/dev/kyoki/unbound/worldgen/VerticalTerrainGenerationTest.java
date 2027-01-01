package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SkyIslands;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryOps;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class VerticalTerrainGenerationTest {
    @Test void biomeOnlyGenerationMatchesCombinedTerrainPalettesAndRuntimeQueries() {
        record Window(String dimension, int bottom, int height) { }
        var registry = biomes();
        var pos = new ChunkPos(-1, 0);
        for (var window : java.util.List.of(new Window("overworld", -128, 128),
                new Window("amplified", -128, 544), new Window("amplified", 448, 64),
                new Window("nether", -96, 320))) {
            var generator = DimensionGenerationProfileTest.generator(window.dimension());
            var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
            var sampler = generator.noise(context).getMultiNoiseSampler();
            var height = HeightLimitView.create(window.bottom(), window.height());
            var biomeOnly = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, height, registry, null);
            var combined = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, height, registry, null);

            VerticalTerrainGeneration.populateBiomes(context, biomeOnly, registry, sampler);
            VerticalTerrainGeneration.apply(context, combined, registry, sampler);
            for (int index = 0; index < biomeOnly.getSectionArray().length; index++) {
                var actual = biomeOnly.getSection(index);
                var expected = combined.getSection(index);
                assertTrue(actual.isEmpty(), "BIOMES must leave the block palettes untouched");
                for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                    assertEquals(expected.getBiome(x, y, z), actual.getBiome(x, y, z), window.toString());

                int blockY = window.bottom() + index * 16 + 12;
                var runtime = VerticalTerrainGeneration.extensionBiome(context, pos.getStartX() + 4, blockY,
                        pos.getStartZ() + 8, registry);
                if (runtime != null) assertEquals(actual.getBiome(1, 3, 2), runtime, window.toString());
            }
            var band = dev.kyoki.unbound.spatial.VerticalTerrain.window(generator.verticalProfile(),
                    context.frame().verticalOrigin(), window.bottom(), height.getTopY());
            assertTrue(band.terrain(window.bottom()) || band.terrain(height.getTopY() - 1), window.toString());
        }
    }

    @Test void upperAmplifiedUsesVegetatedIslandsAndOverlappingChartsAgree() {
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var space = new SpaceId("unbound:overworld");
        var aFrame = new FrameState(SimulationOrigin.zero(space), BigInteger.ONE);
        var bFrame = new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), BigInteger.ONE, 1);
        var a = generator.context(aFrame);
        var b = generator.context(bFrame);
        var surface = surface(a, SkyIslands.Biome.FOREST);
        var column = new ChunkPos(surface);
        int startX = column.getStartX(), startZ = column.getStartZ();
        var left = chunk(column.x, column.z, -512, 1024);
        var right = chunk(column.x - 8192, column.z + 8192, -768, 1024);
        apply(a, left); apply(b, right);
        int grass = 0, wood = 0, air = 0;
        var at = new BlockPos.Mutable();
        for (int y = -512; y < 512; y++) for (int z = startZ; z < startZ + 16; z++) for (int x = startX; x < startX + 16; x++) {
            var state = left.getBlockState(at.set(x, y, z));
            assertEquals(state, right.getBlockState(at.set(x - 131072, y - 256, z + 131072)));
            if (state.isOf(Blocks.GRASS_BLOCK)) grass++;
            if (state.isOf(Blocks.OAK_LOG) || state.isOf(Blocks.BIRCH_LOG) || state.isOf(Blocks.SPRUCE_LOG)) wood++;
            if (state.isAir()) air++;
        }
        assertTrue(grass > 0 && wood > 0 && air > 0, "native palettes must have exposed soil, trees and open sky: " + grass + "/" + wood + "/" + air);
        var registry = biomes();
        for (int y = -512; y < 512; y += 4) {
            var biome = VerticalTerrainGeneration.extensionBiome(a, startX + 8, y, startZ + 8, registry).getKey().orElseThrow();
            assertFalse(biome.getValue().getPath().endsWith("_caves"));
            assertNotEquals(net.minecraft.world.biome.BiomeKeys.DEEP_DARK, biome);
        }
    }

    @Test void generatedSkyBiomesHaveTheirOwnSurfaceAndNativeBiomePalettes() {
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var space = new SpaceId(generator.logicalDimension().toString());
        var context = generator.context(new FrameState(SimulationOrigin.zero(space), BigInteger.ONE));
        for (var biome : java.util.List.of(SkyIslands.Biome.TAIGA, SkyIslands.Biome.MUSHROOM_FIELDS)) {
            var surface = surface(context, biome);
            var column = new ChunkPos(surface);
            int bottom = Math.floorDiv(surface.getY(), 16) * 16 - 32;
            var chunk = chunk(column.x, column.z, bottom, 80);
            apply(context, chunk);
            assertTrue(chunk.getBlockState(surface).isOf(biome == SkyIslands.Biome.TAIGA ? Blocks.PODZOL : Blocks.MYCELIUM));
            var decoration = biome == SkyIslands.Biome.TAIGA ? Blocks.SPRUCE_LOG : Blocks.MUSHROOM_STEM;
            assertTrue(java.util.Arrays.stream(chunk.getSectionArray()).anyMatch(section -> section.hasAny(state -> state.isOf(decoration))));
            chunk.setStatus(net.minecraft.world.chunk.ChunkStatus.BIOMES);
            int quartY = Math.floorDiv(surface.getY(), 4);
            var stored = chunk.getBiomeForNoiseGen(surface.getX() / 4, quartY, surface.getZ() / 4);
            assertEquals(biome == SkyIslands.Biome.TAIGA ? net.minecraft.world.biome.BiomeKeys.TAIGA
                    : net.minecraft.world.biome.BiomeKeys.MUSHROOM_FIELDS, stored.getKey().orElseThrow());
            assertEquals(stored.getKey(), VerticalTerrainGeneration.extensionBiome(context, surface.getX(), quartY * 4, surface.getZ(), biomes()).getKey());
        }
    }

    @Test void upperTableMatchesPointSamplingEvenAcrossCandidateBoundaries() {
        var space = new SpaceId("unbound:overworld");
        var p = ExactInteger.parse("10^(10^100)");
        int empty = 0, occupied = 0, mixed = 0;
        for (int i = 0; i < 128; i++) {
            // Include unaligned chart starts and the +/-448 candidate cut inside a chunk.
            var x = p.add(ExactInteger.of(i % 5 == 0 ? 441 : (i - 64) * 16));
            var z = p.negate().add(ExactInteger.of((i * 47 % 101 - 48) * 16));
            var y = ExactInteger.of(320 + (i & 15) * 16);
            var direct = SkyIslands.at(154, space, x, y, z);
            var table = new VerticalTerrainGeneration.UpperColumns(SkyIslands.at(154, space, x, y, z), 1712);
            for (int dy = direct.groupBottom(0); dy < 1712; dy += 256) {
                int land = 0;
                for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                    var expected = direct.column(dx, dy, dz);
                    assertEquals(expected, table.column(dx, dy, dz));
                    if (expected.bottom() <= expected.surface()) land++;
                }
                if (land == 0) empty++;
                else if (land == 256) occupied++;
                else mixed++;
            }
        }
        assertTrue(empty > 0 && occupied > 0 && mixed > 0);
    }

    @Test void emptySkyNeedsNoDenseColumnTable() {
        var space = new SpaceId("unbound:overworld");
        var sky = SkyIslands.at(154, space, ExactInteger.ZERO, ExactInteger.of(320), ExactInteger.ZERO);
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var id = Thread.currentThread().getId();
        for (int pass = 0; pass < 3; pass++) {
            int empty = 0;
            long start = bean.getThreadAllocatedBytes(id);
            for (int i = 0; i < 1024; i++) {
                var upper = new VerticalTerrainGeneration.UpperColumns(sky, 256);
                var c = upper.column(i & 15, (i >> 4) & 255, (i >> 8) & 15);
                if (c.bottom() > c.surface()) empty++;
            }
            long bytes = bean.getThreadAllocatedBytes(id) - start;
            assertEquals(1024, empty);
            if (pass == 2) assertTrue(bytes < 256 * 1024, "open atmosphere allocated " + bytes);
        }
    }

    @Test void authoredIslandsRequireACompatibleVersionAndKeepSurfacesAcrossFrames() {
        var lookup = WorldgenSampling.registries();
        var ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
        var codec = LogicalChunkGenerator.CODEC;
        var json = JsonParser.parseString("""
                {"biome_source":{"type":"minecraft:checkerboard","scale":0,
                "biomes":["minecraft:mushroom_fields","minecraft:grove","minecraft:taiga"]},
                "logical_dimension":"foreign:alternating","checkerboard_generation":"quart_v1",
                "settings":"minecraft:amplified","feature_merge":"ore_hosts_v1","coordinate_identity":"compact_numeric"}
                """).getAsJsonObject();
        assertTrue(codec.parse(ops, json).error().isPresent());
        json.addProperty("island_biomes", "unknown");
        assertTrue(codec.parse(ops, json).error().isPresent());
        json.addProperty("island_biomes", "authored_v1");
        var board = codec.parse(ops, json).getOrThrow(false, fail -> {});
        json.addProperty("settings", "minecraft:overworld");
        assertTrue(codec.parse(ops, json).error().isPresent());
        json.addProperty("settings", "minecraft:amplified");
        // Vanilla scale 30 shifts quart coordinates by 32 (masked to zero).
        // Sample a non-aligned origin and both sides of the decoration halo.
        json.getAsJsonObject("biome_source").addProperty("scale", 30);
        var fine = codec.parse(ops, json).result().orElseThrow();
        fine.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 154);
        var origin = SimulationOrigin.zero(new SpaceId("foreign:alternating"));
        var context = fine.context(new FrameState(origin, ExactInteger.ONE));
        var anchor = surface(context, SkyIslands.Biome.MUSHROOM_FIELDS);
        int x0 = anchor.getX() - 3, z0 = anchor.getZ() - 5;
        var chart = VerticalTerrainGeneration.skyIslands(context, x0, anchor.getY(), z0);
        var pattern = java.util.List.of(SkyIslands.Biome.MUSHROOM_FIELDS, SkyIslands.Biome.GROVE, SkyIslands.Biome.TAIGA);
        var seen = java.util.EnumSet.noneOf(SkyIslands.Biome.class);
        for (int dz = -8; dz < 24; dz++) for (int dx = -8; dx < 24; dx++) {
            var c = chart.column(dx, 0, dz);
            if (c.bottom() > c.surface()) continue;
            int index = Math.floorMod(Math.floorDiv(x0 + dx, 4) + Math.floorDiv(z0 + dz, 4), 3);
            assertEquals(pattern.get(index), c.biome());
            seen.add(c.biome());
        }
        assertEquals(3, seen.size());
        json.remove("checkerboard_generation");
        assertTrue(codec.parse(ops, json).error().isPresent());
        json.add("biome_source", JsonParser.parseString("""
                {"type":"minecraft:fixed","biome":"minecraft:desert"}
                """));
        json.addProperty("extension_generation", "fixed_v1");
        assertTrue(codec.parse(ops, json).error().isPresent());
        json.getAsJsonObject("biome_source").addProperty("biome", "minecraft:mushroom_fields");
        var fixed = codec.parse(ops, json).getOrThrow(false, fail -> {});
        var space = new SpaceId("foreign:alternating");
        var p = ExactInteger.parse("10^(10^100)");
        var keys = java.util.List.of(BiomeKeys.MUSHROOM_FIELDS, BiomeKeys.GROVE, BiomeKeys.TAIGA);
        for (var selected : java.util.List.of(board, fixed)) {
            var encoded = codec.encodeStart(ops, selected).result().orElseThrow();
            assertEquals("authored_v1", encoded.getAsJsonObject().get("island_biomes").getAsString());
            var generator = codec.parse(ops, encoded).result().orElseThrow();
            generator.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 154);
            var a = generator.context(new FrameState(new SimulationOrigin(space, p, p.negate().add(ExactInteger.ONE)), ExactInteger.ONE));
            var b = generator.context(new FrameState(new SimulationOrigin(space, p.add(ExactInteger.ONE), p.negate()), ExactInteger.ONE, 1));
            for (var biome : selected == fixed ? java.util.List.of(SkyIslands.Biome.MUSHROOM_FIELDS)
                    : java.util.List.of(SkyIslands.Biome.MUSHROOM_FIELDS, SkyIslands.Biome.GROVE, SkyIslands.Biome.TAIGA)) {
                var center = surface(a, biome);
                var pos = new ChunkPos(center);
                var key = selected == fixed ? BiomeKeys.MUSHROOM_FIELDS : keys.get(Math.floorMod(pos.x + pos.z + 8192, 3));
                assertEquals(biome.name().toLowerCase(java.util.Locale.ROOT), key.getValue().getPath());
                var expected = switch (biome) {
                    case MUSHROOM_FIELDS -> Blocks.MYCELIUM;
                    case GROVE -> Blocks.SNOW_BLOCK;
                    case TAIGA -> Blocks.PODZOL;
                    default -> throw new AssertionError(biome);
                };
                int x = center.getX(), y = center.getY(), z = center.getZ();
                int bottom = (y & -16) - 32;
                var left = chunk(pos.x, pos.z, bottom, 80);
                var right = chunk(pos.x - 8192, pos.z + 8192, bottom - 256, 80);
                apply(a, left);
                apply(b, right);
                var registry = biomes();
                var only = chunk(pos.x, pos.z, bottom, 80);
                VerticalTerrainGeneration.populateBiomes(a, only, registry, null);
                var ore = new VerticalTerrainGeneration.OreGeometry(a, registry, pos.getStartX(), bottom, pos.getStartZ(), bottom + 80);
                assertTrue(ore.biome(x, y, z).matchesKey(key));
                assertTrue(ore.block(x, y, z).isOf(expected));
                assertTrue(VerticalTerrainGeneration.extensionBiome(a, x, y, z, registry).matchesKey(key));
                assertTrue(VerticalTerrainGeneration.column(a, x, z, left, null).getState(y).isOf(expected));
                assertTrue(left.getBlockState(center).isOf(expected));
                for (int i = 0; i < 5; i++) {
                    for (var c : java.util.List.of(left, right, only))
                        assertTrue(c.getSection(i).getBiome(2, 1, 2).matchesKey(key));
                    for (int dy = 0; dy < 16; dy++) for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++)
                        assertEquals(left.getSection(i).getBlockState(dx, dy, dz), right.getSection(i).getBlockState(dx, dy, dz));
                }
                if (selected == fixed) assertTrue(java.util.Arrays.stream(left.getSectionArray())
                        .anyMatch(section -> section.hasAny(state -> state.isOf(Blocks.MUSHROOM_STEM))));
            }
        }
    }

    private static BlockPos surface(GenerationContext context, SkyIslands.Biome biome) {
        var islands = VerticalTerrainGeneration.skyIslands(context, 0, 0, 0);
        for (int y : new int[]{-320, -64, 192, 448}) {
            for (int z = 24; z < 8192; z += 64) for (int x = 24; x < 8192; x += 64) {
                var column = islands.column(x, y, z);
                if (column.biome() == biome && column.surface() - column.bottom() >= 20
                        && (biome != SkyIslands.Biome.TAIGA || column.podzol()))
                    return new BlockPos(x, column.surface(), z);
            }
        }
        throw new AssertionError("No substantial sky terrain for " + biome);
    }

    @Test void deepAndSkyOreRecipesComeFromNativeBiomeRegistrations() {
        var nether = DimensionGenerationProfileTest.generator("nether");
        var amplified = DimensionGenerationProfileTest.generator("amplified");
        var registry = biomes();
        var netherDefinitions = recipeIds(nether, registry);
        var skyDefinitions = recipeIds(amplified, registry);
        assertTrue(netherDefinitions.contains("ore_quartz_nether"));
        assertTrue(netherDefinitions.contains("ore_debris_small"));
        assertFalse(netherDefinitions.contains("ore_copper"));
        assertTrue(skyDefinitions.contains("ore_copper"));
        assertTrue(skyDefinitions.contains("ore_emerald"), "sky biomes include native mountain ore registrations");
        assertFalse(skyDefinitions.contains("ore_quartz_nether"));
        assertTrue(recipeIds(DimensionGenerationProfileTest.generator("end"), registry).isEmpty());
    }

    private static java.util.Set<String> recipeIds(LogicalChunkGenerator generator,
            net.minecraft.registry.Registry<net.minecraft.world.biome.Biome> registry) {
        var expected = new java.util.IdentityHashMap<net.minecraft.world.gen.feature.PlacedFeature, String>();
        for (var biome : VerticalTerrainGeneration.oreBiomes(generator.verticalProfile(), registry))
            for (var step : biome.value().getGenerationSettings().getFeatures()) for (var entry : step)
                entry.getKey().ifPresent(key -> expected.put(entry.value(), key.getValue().getPath()));
        return ExtensionOreGeneration.discover(generator, VerticalTerrainGeneration.oreBiomes(generator.verticalProfile(), registry))
                .stream().map(recipe -> expected.get(recipe.placed())).collect(java.util.stream.Collectors.toSet());
    }

    @Test void nativeHeightBandMappingWorksBeyondAnyPrimitiveAxis() {
        var huge = dev.kyoki.unbound.spatial.ExactInteger.pow2(dev.kyoki.unbound.spatial.ExactInteger.of(Integer.MAX_VALUE));
        // 2^(2^31-1) = 128 mod 384 (positive multiple of 128 and 2 mod 3).
        assertEquals(192, ExtensionOreGeneration.bandOffset(huge, -64, 384));
        assertEquals(320, ExtensionOreGeneration.bandOffset(huge.negate(), -64, 384));
        var exponent = dev.kyoki.unbound.spatial.ExactInteger.pow2(dev.kyoki.unbound.spatial.ExactInteger.of(4097));
        assertFalse(exponent.isDense());
        var nested = dev.kyoki.unbound.spatial.ExactInteger.pow2(exponent);
        assertEquals(320, ExtensionOreGeneration.bandOffset(nested, -64, 384));
        assertEquals(192, ExtensionOreGeneration.bandOffset(nested.negate(), -64, 384));
        assertEquals(0, ExtensionOreGeneration.bandOffset(nested, 0, 128));
        var random = new java.util.Random(1478);
        for (int width : new int[]{1, 16, 128, 272, 384, 512, 1536}) for (int i = 0; i < 48; i++) {
            var y = new BigInteger(280, random);
            if ((i & 1) != 0) y = y.negate();
            int expected = y.add(BigInteger.valueOf(64)).mod(BigInteger.valueOf(width)).intValueExact();
            assertEquals(expected, ExtensionOreGeneration.bandOffset(dev.kyoki.unbound.spatial.ExactInteger.of(y), -64, width));
        }
        var named = dev.kyoki.unbound.spatial.ExactInteger.parse("TREE(3)-65");
        assertEquals(383, ExtensionOreGeneration.bandOffset(named, -64, 384));
        assertEquals(0, ExtensionOreGeneration.bandOffset(named.add(dev.kyoki.unbound.spatial.ExactInteger.ONE), -64, 384));
    }

    @Test void coordinateDependentOreCountsSampleTheAtlasButKeepOriginalCandidates() {
        var random = net.minecraft.util.math.random.Random.create(31L);
        var origin = new BlockPos(5, 62, 9);
        for (var modifier : java.util.List.of(
                net.minecraft.world.gen.placementmodifier.NoiseBasedCountPlacementModifier.of(10, 63, 1),
                net.minecraft.world.gen.placementmodifier.NoiseThresholdCountPlacementModifier.of(0, 0, 3))) {
            long referenceAtOwnerZero = modifier.getPositions(null, random, origin).count();
            boolean varies = false;
            for (int i = 1; i <= 9; i++) {
                int x = i * 173, z = i * 197;
                long expected = modifier.getPositions(null, random, origin.add(x, 0, z)).count();
                var actual = ExtensionOreGeneration.positions(modifier, null, random, origin, x, z).toList();
                assertEquals(expected, actual.size());
                for (BlockPos placed : actual) assertSame(origin, placed);
                varies |= expected != referenceAtOwnerZero;
            }
            assertTrue(varies, "the production count is not frozen at owner-local zero");
        }
    }

    @Test void realProtoChunksContainDeepHostRockAndCavesAtHugeYAndAgreeAcrossCharts() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var space = new SpaceId("unbound:overworld");
        BigInteger far = BigInteger.TEN.pow(100).negate();
        var a = generator.context(new FrameState(SimulationOrigin.zero(space), far));
        var b = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), far));
        var left = chunk(0, 0, -128, 256);
        var right = chunk(-8192, 8192, -128, 256);
        apply(a, left); apply(b, right);
        int rock = 0, cave = 0;
        var pos = new BlockPos.Mutable();
        for (int y = -128; y < 128; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var state = left.getBlockState(pos.set(x, y, z));
            assertEquals(state, right.getBlockState(pos.set(x - 131072, y, z + 131072)));
            assertFalse(state.isOf(Blocks.BEDROCK));
            if (state.isAir()) cave++; else rock++;
        }
        assertTrue(rock > 0 && cave > 0, "native palettes contain actual rock and open caves");
    }

    @Test void netherExtendsInBothDirectionsWhileAnArbitraryUpperColumnCanRemainOpenSky() {
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            for (int sign : new int[]{-1, 1}) {
                var context = generator.context(new FrameState(SimulationOrigin.zero(new SpaceId(generator.logicalDimension().toString())), BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(sign))));
                var chunk = chunk(0, 0, -128, 256); apply(context, chunk);
                int blocks = 0;
                for (var section : chunk.getSectionArray()) if (!section.isEmpty()) blocks++;
                assertEquals(dimension.equals("nether") || dimension.equals("overworld") && sign < 0, blocks > 0, dimension + " direction " + sign);
            }
        }
    }

    @Test void nativeBedrockFacesAreReplacedAndNativeFeatureBlocksRemain() {
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = DimensionGenerationProfileTest.generator(dimension);
            var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
            var chunk = chunk(0, 0, -64, 384);
            var p = new BlockPos(1, dimension.equals("overworld") ? -64 : 0, 1);
            chunk.setBlockState(p, Blocks.BEDROCK.getDefaultState(), false);
            var feature = new BlockPos(2, 140, 2);
            chunk.setBlockState(feature, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            apply(context, chunk);
            assertFalse(chunk.getBlockState(p).isOf(Blocks.BEDROCK));
            assertFalse(chunk.getBlockState(p).isAir());
            assertTrue(chunk.getBlockState(feature).isOf(Blocks.DIAMOND_BLOCK));
        }
    }

    private static net.minecraft.registry.Registry<net.minecraft.world.biome.Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new net.minecraft.registry.SimpleRegistry<net.minecraft.world.biome.Biome>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> net.minecraft.registry.Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }

    private static ProtoChunk chunk(int x, int z, int bottom, int height) {
        return new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(bottom, height),
                biomes(), null);
    }
    private static void apply(GenerationContext context, ProtoChunk chunk) {
        VerticalTerrainGeneration.apply(context, chunk, biomes(),
                context.generator().noise(context.generator().context(FrameState.zero(context.frame().space()))).getMultiNoiseSampler());
    }
}
