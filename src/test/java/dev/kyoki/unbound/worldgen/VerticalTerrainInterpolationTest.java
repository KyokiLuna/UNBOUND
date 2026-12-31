package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import io.netty.buffer.Unpooled;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class VerticalTerrainInterpolationTest {
    @Test void oreHeightmapsMatchEveryScalarColumnAtJoinsAndInBothDirections() {
        var biomes = biomes();
        int columns = 0;
        for (var dimension : List.of("nether", "overworld")) {
            var generator = generator(dimension);
            var origin = FrameState.zero(new SpaceId(generator.logicalDimension().toString())).origin();
            for (var sector : List.of(BigInteger.ZERO, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate())) {
                var context = generator.context(new FrameState(origin, sector));
                for (int base : new int[]{-448, -128, 0, 128, 512}) {
                    int height = dimension.equals("nether") ? 128 : 384;
                    int x0 = base - 16, z0 = -base;
                    var geometry = new VerticalTerrainGeneration.OreGeometry(context, biomes, x0, base - 24, z0, base + height + 24);
                    for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
                        int min = base + (x & 3), max = base + height - (z & 3);
                        for (var type : Heightmap.Type.values()) {
                            var predicate = type.getBlockPredicate();
                            int expected = min;
                            for (int y = max - 1; y >= min; y--) {
                                if (predicate.test(geometry.block(x, y, z))) { expected = y + 1; break; }
                            }
                            assertEquals(expected, geometry.top(type, x, z, min, max));
                        }
                        columns++;
                    }
                }
            }
        }
        assertEquals(7680, columns);
    }

    @Test void standardNetherUsesAllRegisteredClimatesAcrossPalettesQueriesOwnersAndExposedFloors() {
        checkRegisteredClimates(NetherExtensions.FORESTS);
        checkRegisteredClimates(NetherExtensions.SUPPORT);
    }

    private void checkRegisteredClimates(NetherExtensions revision) {
        var lookup = WorldgenSampling.registries();
        var registry = biomes();
        var raw = generator("nether");
        var previous = raw.forStorage(false, NetherExtensions.TWISTING);
        var current = raw.forStorage(false, revision);
        assertEquals(revision == NetherExtensions.SUPPORT, current.extensionSupport());
        assertEquals(3, previous.extensionBiomes(registry).size());
        assertEquals(5, current.extensionBiomes(registry).size());
        var entries = lookup.getWrapperOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists.NETHER).value().getEntries();
        var expectedKeys = entries.getEntries().stream().map(e -> e.getSecond().getKey().orElseThrow()).toList();
        assertEquals(expectedKeys, current.extensionBiomes(registry).stream().map(b -> b.getKey().orElseThrow()).toList());
        var noises = lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS);
        current.initializeSampling(noises, 31);
        previous.initializeSampling(noises, 31);
        var origin = FrameState.zero(new SpaceId(current.logicalDimension().toString())).origin();
        for (int sign : new int[]{-1, 1}) {
            var frame = new FrameState(origin, BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(sign)));
            var context = current.context(frame);
            var queries = new LogicalBiomeQueries(context, registry);
            var seen = new java.util.HashSet<net.minecraft.registry.RegistryKey<Biome>>();
            var surfaces = new java.util.HashSet<Block>();
            for (int index = 0; index < 48; index++) {
                int x0 = -48 + index * 256, z0 = 32 - index * 128;
                var target = new ProtoChunk(new ChunkPos(x0 >> 4, z0 >> 4), UpgradeData.NO_UPGRADE_DATA,
                        HeightLimitView.create(-128, 512), registry, null);
                var owner = new VerticalTerrainGeneration.OreGeometry(context, registry, x0, -152, z0, 408);
                var old = new VerticalTerrainGeneration.OreGeometry(previous.context(frame), registry, x0, -152, z0, 408);
                VerticalTerrainGeneration.populateBiomes(context, target, registry, null);
                target.setStatus(net.minecraft.world.chunk.ChunkStatus.BIOMES);
                var terrain = context.extensionTerrain(x0, -128, z0);
                for (int y = -128; y < 384; y += 4) for (int dx : new int[]{0, 4, 12}) {
                    int x = x0 + dx, z = z0 + 12 - dx;
                    var climate = terrain.netherClimate(dx, y + 128, 12 - dx);
                    var point = net.minecraft.world.biome.source.util.MultiNoiseUtil.createNoiseValuePoint(
                            climate.temperature(), climate.humidity(), 0, 0, 0, 0);
                    var key = entries.getValueSimple(point).getKey().orElseThrow();
                    seen.add(key);
                    var expected = registry.entryOf(key);
                    assertEquals(expected, target.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2));
                    assertEquals(expected, queries.sample(x >> 2, y >> 2, z >> 2));
                    assertEquals(expected, owner.biome(x, y, z));
                }
                VerticalTerrainGeneration.apply(context, target, registry, null);
                var column = VerticalTerrainGeneration.column(context, x0 + 3, z0 + 9, target, null);
                var pos = new net.minecraft.util.math.BlockPos.Mutable();
                for (int y = -128; y < 384; y++) {
                    int x = x0 + 3, z = z0 + 9;
                    var before = old.block(x, y, z);
                    var actual = owner.block(x, y, z);
                    assertSame(actual, column.getState(y));
                    assertSame(actual, target.getBlockState(pos.set(x, y, z)));
                    boolean wasFloor = before.isOf(Blocks.NETHERRACK) || before.isOf(Blocks.SOUL_SOIL);
                    if (!wasFloor || !old.block(x, y + 1, z).isAir()) {
                        assertSame(before, actual);
                        continue;
                    }
                    var biome = target.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2);
                    var floor = biome.matchesKey(BiomeKeys.CRIMSON_FOREST) ? Blocks.CRIMSON_NYLIUM
                            : biome.matchesKey(BiomeKeys.WARPED_FOREST) ? Blocks.WARPED_NYLIUM
                            : biome.matchesKey(BiomeKeys.SOUL_SAND_VALLEY) ? Blocks.SOUL_SOIL : Blocks.NETHERRACK;
                    assertSame(floor.getDefaultState(), actual);
                    surfaces.add(floor);
                }
                if (seen.containsAll(expectedKeys) && surfaces.size() == 4) break;
            }
            assertEquals(new java.util.HashSet<>(expectedKeys), seen);
            assertEquals(java.util.Set.of(Blocks.NETHERRACK, Blocks.SOUL_SOIL, Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM), surfaces);
        }
    }

    @Test void exposedNetherFloorsAgreeInChunksColumnsAndPrivateOwnersAcrossBothSigns() {
        var lookup = WorldgenSampling.registries();
        var biomes = biomes();
        int floors = 0;
        for (var key : List.of(BiomeKeys.SOUL_SAND_VALLEY, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.NETHER_WASTES)) {
            var json = com.google.gson.JsonParser.parseString("""
                    {"biome_source":{"type":"minecraft:fixed","biome":"%s"},"settings":"minecraft:nether",
                     "extension_generation":"fixed_v1"}
                    """.formatted(key.getValue()));
            var raw = LogicalChunkGenerator.CODEC.parse(net.minecraft.registry.RegistryOps.of(
                    com.mojang.serialization.JsonOps.INSTANCE, lookup), json).result().orElseThrow();
            var current = raw.forStorage(false, NetherExtensions.FLORA);
            var before = raw.forStorage(false, NetherExtensions.MUSHROOMS);
            for (var g : List.of(before, current)) g.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 31);
            var origin = FrameState.zero(new SpaceId(current.logicalDimension().toString())).origin();
            var sampler = current.noise(current.context(new FrameState(origin, BigInteger.ZERO))).getMultiNoiseSampler();
            var expected = key == BiomeKeys.SOUL_SAND_VALLEY ? Blocks.SOUL_SOIL
                    : key == BiomeKeys.CRIMSON_FOREST ? Blocks.CRIMSON_NYLIUM
                    : key == BiomeKeys.WARPED_FOREST ? Blocks.WARPED_NYLIUM : Blocks.NETHERRACK;
            for (int sign : new int[]{-1, 1}) {
                var frame = new FrameState(origin, BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(sign)));
                var context = current.context(frame);
                var target = source(biomes, false);
                var legacy = source(biomes, false);
                VerticalTerrainGeneration.apply(before.context(frame), legacy, biomes, sampler);
                VerticalTerrainGeneration.apply(context, target, biomes, sampler);
                var owner = new VerticalTerrainGeneration.OreGeometry(context, biomes, -48, -152, 32, 408);
                var pos = new net.minecraft.util.math.BlockPos.Mutable();
                int exposed = 0;
                for (int x = -48; x < -32; x++) for (int z = 32; z < 48; z++) {
                    var column = VerticalTerrainGeneration.column(context, x, z, target, null);
                    for (int y = -128; y < 384; y++) {
                        var old = legacy.getBlockState(pos.set(x, y, z));
                        var actual = target.getBlockState(pos);
                        if (y < 383) {
                            boolean surface = old.isOf(Blocks.NETHERRACK) && legacy.getBlockState(pos.set(x, y + 1, z)).isAir();
                            if (surface) exposed++;
                            assertSame(surface ? expected.getDefaultState() : old, actual);
                        }
                        assertSame(actual, owner.block(x, y, z));
                        assertSame(actual, column.getState(y));
                    }
                }
                assertTrue(exposed > 0, key + " " + sign);
                floors += exposed;
            }
        }
        System.out.println("UNBOUND_EXPOSED_FLOORS " + floors);
    }

    @Test void compactGridRetainsBothInterpolationCornersForEveryExtensionCell() {
        var near = VerticalTerrain.window(VerticalTerrain.Profile.NORMAL, BigInteger.ZERO, -768, 768);
        assertEquals(new VerticalTerrain.GridRows(0, 147, 89, 47), VerticalTerrainGeneration.gridRows(near, -768, 768));
        for (var profile : VerticalTerrain.Profile.values()) for (int height : new int[]{384, 1536, 4064})
            for (int offset : new int[]{-8, -2, -1, 0, 1, 2, 8}) {
                int bottom = -height / 2, top = bottom + height;
                var vertical = new dev.kyoki.unbound.spatial.VerticalOrigin(dev.kyoki.unbound.spatial.ExactInteger.ZERO, offset);
                var window = VerticalTerrain.window(profile, vertical, bottom, top);
                var rows = VerticalTerrainGeneration.gridRows(window, bottom, top);
                int fullRows = height / VerticalTerrain.GRID_STEP + 2;
                var compact = new VerticalTerrain.Sample[rows == null ? 0 : rows.count() * 9];
                for (int i = 0; i < compact.length; i++) compact[i] = new VerticalTerrain.Sample(i, i, i);
                var full = rows == null ? new VerticalTerrain.Sample[fullRows * 9]
                        : VerticalTerrainGeneration.scatterGrid(rows, fullRows, compact);
                if (rows != null) for (int i = 0; i < compact.length; i++)
                    assertSame(compact[i], full[rows.physical(i / 9) * 9 + i % 9]);
                for (int y = bottom; y < top; y++) if (window.terrain(y)) {
                    int cell = (y - bottom) / VerticalTerrain.GRID_STEP;
                    assertNotNull(full[cell * 9], profile + " base Y " + y);
                    assertNotNull(full[(cell + 1) * 9], profile + " upper corner Y " + y);
                }
            }
    }

    @Test void cellProofAllowsClearThresholdsAndRejectsRoundingAmbiguity() {
        for (double threshold : new double[]{0, 0.28, -0.28, 0.30, -0.30}) {
            assertTrue(VerticalTerrainGeneration.InterpolationBounds.enclose(threshold + 0.01, threshold + 0.02).avoids(threshold));
            assertTrue(VerticalTerrainGeneration.InterpolationBounds.enclose(threshold - 0.02, threshold - 0.01).avoids(threshold));
            assertFalse(VerticalTerrainGeneration.InterpolationBounds.enclose(Math.nextUp(threshold), threshold + 0.02).avoids(threshold));
            assertFalse(VerticalTerrainGeneration.InterpolationBounds.enclose(threshold - 0.02, Math.nextDown(threshold)).avoids(threshold));
        }
    }

    @Test void completeBlocksBiomesAndHeightmapsMatchTheAcceptedScalarPassAcrossJoinsAndPages() {
        var biomes = biomes();
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = generator(dimension);
            var origin = FrameState.zero(new SpaceId(generator.logicalDimension().toString())).origin();
            for (FrameState frame : new FrameState[]{new FrameState(origin, BigInteger.ZERO),
                    new FrameState(origin, BigInteger.ZERO, -1),
                    new FrameState(origin, dimension.equals("overworld") ? BigInteger.TEN.pow(100).negate() : BigInteger.TEN.pow(100))}) {
                var context = generator.context(frame);
                var sampler = generator.noise(generator.context(new FrameState(origin, BigInteger.ZERO))).getMultiNoiseSampler();
                for (boolean markers : new boolean[]{false, true}) {
                    var actual = source(biomes, markers); var expected = source(biomes, markers);
                    referenceApply(context, expected, biomes, sampler);
                    VerticalTerrainGeneration.apply(context, actual, biomes, sampler);
                    for (int section = 0; section < actual.getSectionArray().length; section++) {
                        var a = actual.getSection(section); var e = expected.getSection(section);
                        assertSectionCounts(e, a);
                        var provider = PalettedContainer.PaletteProvider.BLOCK_STATE;
                        var expectedPalette = e.getBlockStateContainer().serialize(Block.STATE_IDS, provider);
                        var actualPalette = a.getBlockStateContainer().serialize(Block.STATE_IDS, provider);
                        assertEquals(expectedPalette.paletteEntries(), actualPalette.paletteEntries());
                        assertArrayEquals(expectedPalette.storage().map(java.util.stream.LongStream::toArray).orElseGet(() -> new long[0]),
                                actualPalette.storage().map(java.util.stream.LongStream::toArray).orElseGet(() -> new long[0]));
                        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                            assertEquals(e.getBlockState(x, y, z), a.getBlockState(x, y, z), "complete scalar block field for " + dimension);
                        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                            assertEquals(e.getBiome(x, y, z), a.getBiome(x, y, z), "complete scalar biome field for " + dimension);
                    }
                    for (Heightmap.Type type : Heightmap.Type.values())
                        assertArrayEquals(expected.getHeightmap(type).asLongArray(), actual.getHeightmap(type).asLongArray(), dimension + " " + type);
                }
            }
        }
    }

    @Test void whollyOwnedSectionsOverwriteNonBedrockMarkersWithoutAliasingTheirOldPalette() {
        var biomes = biomes(); var generator = generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId("unbound:overworld")));
        var sampler = generator.noise(context).getMultiNoiseSampler();
        var actual = source(biomes, false); var expected = source(biomes, false);
        for (var chunk : new ProtoChunk[]{actual, expected})
            for (int y = chunk.getBottomY(); y < chunk.getTopY(); y += 16) {
                chunk.setBlockState(chunk.getPos().getBlockPos(3, y + 1, 4), Blocks.STONE.getDefaultState(), false);
                chunk.setBlockState(chunk.getPos().getBlockPos(4, y + 2, 5), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
                chunk.setBlockState(chunk.getPos().getBlockPos(5, y + 3, 6), Blocks.CAVE_AIR.getDefaultState(), false);
                chunk.setBlockState(chunk.getPos().getBlockPos(6, y + 4, 7), Blocks.GLASS.getDefaultState(), false);
                chunk.setBlockState(chunk.getPos().getBlockPos(7, y + 5, 8), Blocks.WATER.getDefaultState(), false);
            }
        var original = actual.getSection(0);
        referenceApply(context, expected, biomes, sampler);
        VerticalTerrainGeneration.apply(context, actual, biomes, sampler);
        var result = actual.getSection(0);
        assertNotSame(original, result, "an unregistered native section wholly owned by extension terrain has a private packed replacement");
        assertEquals(Blocks.WATER.getDefaultState(), original.getBlockState(7, 5, 8), "old palette stays independent");
        for (int section = 0; section < actual.getSectionArray().length; section++) {
            var a = actual.getSection(section); var e = expected.getSection(section);
            assertSectionCounts(e, a);
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                assertEquals(e.getBlockState(x, y, z), a.getBlockState(x, y, z));
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                assertEquals(e.getBiome(x, y, z), a.getBiome(x, y, z));
        }
        for (Heightmap.Type type : Heightmap.Type.values())
            assertArrayEquals(expected.getHeightmap(type).asLongArray(), actual.getHeightmap(type).asLongArray());
        // Exercise the new palette's native resize listener, with enough additional distinct states.
        BlockState saved = expected.getSection(0).getBlockState(0, 0, 0);
        int x = 0;
        for (var block : new Block[]{Blocks.WHITE_WOOL, Blocks.ORANGE_WOOL, Blocks.MAGENTA_WOOL, Blocks.LIGHT_BLUE_WOOL,
                Blocks.YELLOW_WOOL, Blocks.LIME_WOOL, Blocks.PINK_WOOL, Blocks.GRAY_WOOL, Blocks.LIGHT_GRAY_WOOL,
                Blocks.CYAN_WOOL, Blocks.PURPLE_WOOL, Blocks.BLUE_WOOL, Blocks.BROWN_WOOL, Blocks.GREEN_WOOL,
                Blocks.RED_WOOL, Blocks.BLACK_WOOL}) result.setBlockState(x++, 0, 0, block.getDefaultState(), false);
        assertEquals(Blocks.WHITE_WOOL.getDefaultState(), result.getBlockState(0, 0, 0));
        assertEquals(Blocks.BLACK_WOOL.getDefaultState(), result.getBlockState(15, 0, 0));
        assertEquals(saved, expected.getSection(0).getBlockState(0, 0, 0));
        assertEquals(Blocks.WATER.getDefaultState(), original.getBlockState(7, 5, 8));
    }

    @Test void registeredFeatureSectionsKeepNativeIdentityAndEveryOrderedWrite() {
        var biomes = biomes(); var generator = generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId("unbound:overworld")));
        var sampler = generator.noise(context).getMultiNoiseSampler();
        var actual = source(biomes, false); var expected = source(biomes, false);
        var original = actual.getSectionArray().clone();
        var actualWrites = new GenerationWrites(); var expectedWrites = new GenerationWrites();
        assertFalse(((GenerationWrites.Section)original[0]).unbound$hasFeatureWrites());
        actualWrites.register(actual); expectedWrites.register(expected);
        assertTrue(((GenerationWrites.Section)original[0]).unbound$hasFeatureWrites());
        expectedWrites.call(() -> { referenceApply(context, expected, biomes, sampler); return null; });
        actualWrites.call(() -> { VerticalTerrainGeneration.apply(context, actual, biomes, sampler); return null; });
        var expectedIntents = expectedWrites.intents(expected.getPos().toLong());
        assertFalse(expectedIntents.isEmpty(), "the scalar oracle actually records extension writes");
        assertEquals(List.copyOf(expectedIntents.entrySet()), List.copyOf(actualWrites.intents(actual.getPos().toLong()).entrySet()));
        for (int i = 0; i < original.length; i++) {
            assertSame(original[i], actual.getSection(i));
            assertSectionCounts(expected.getSection(i), actual.getSection(i));
        }
    }

    @Test void customBlockContainersRetainTheirNativeMutationCallbacks() {
        var biomes = biomes(); var generator = generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId("unbound:overworld")));
        var palette = new CountingPalette();
        var section = new ChunkSection(palette, new ChunkSection(biomes).getBiomeContainer());
        var chunk = new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(),
                HeightLimitView.create(-128, 16), biomes, null);
        VerticalTerrainGeneration.apply(context, chunk, biomes, generator.noise(context).getMultiNoiseSampler());
        assertSame(section, chunk.getSection(0));
        assertSame(palette, section.getBlockStateContainer());
        assertTrue(palette.writes > 0, "an unknown native container keeps its original voxel mutation path");
        assertFalse(section.isEmpty());
    }

    private static void assertSectionCounts(ChunkSection expected, ChunkSection actual) {
        assertEquals(expected.isEmpty(), actual.isEmpty());
        assertEquals(expected.hasRandomBlockTicks(), actual.hasRandomBlockTicks());
        assertEquals(expected.hasRandomFluidTicks(), actual.hasRandomFluidTicks());
        var expectedPacket = new PacketByteBuf(Unpooled.buffer());
        var actualPacket = new PacketByteBuf(Unpooled.buffer());
        try {
            expected.toPacket(expectedPacket); actual.toPacket(actualPacket);
            assertEquals(expectedPacket.getShort(0), actualPacket.getShort(0), "native serialized nonempty-block count");
        } finally { expectedPacket.release(); actualPacket.release(); }
    }

    private static final class CountingPalette extends PalettedContainer<BlockState> {
        int writes;
        CountingPalette() { super(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE); }
        @Override public BlockState swapUnsafe(int x, int y, int z, BlockState state) {
            writes++;
            return super.swapUnsafe(x, y, z, state);
        }
    }

    @Test void unchangedNativeAirSectionsDoNotVisitEveryBlock() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId("unbound:overworld")));
        var biomes = biomes();
        var view = HeightLimitView.create(-64, 384);
        var sections = new CountingSection[view.countVerticalSections()];
        for (int i = 0; i < sections.length; i++) sections[i] = new CountingSection(biomes);
        var chunk = new ProtoChunk(new ChunkPos(-2, -1), UpgradeData.NO_UPGRADE_DATA, sections,
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), view, biomes, null);
        VerticalTerrainGeneration.apply(context, chunk, biomes, generator.noise(context).getMultiNoiseSampler());
        int visits = 0;
        for (var section : sections) { visits += section.visits; assertTrue(section.isEmpty()); }
        assertEquals(0, visits, "native AIR without extension terrain or bedrock needs no section voxel scan");
    }

    @Test void optimizedInterpolationRetainsEveryReferenceDoubleIncludingNegativeTileCorners() throws Exception {
        var terrain = new VerticalTerrain(0x71ca1L, new SpaceId("unbound:overworld"), 1);
        var type = Class.forName(VerticalTerrainGeneration.class.getName() + "$Field");
        var constructor = type.getDeclaredConstructor(VerticalTerrain.Context.class, int.class);
        var evaluate = type.getDeclaredMethod("evaluate", int.class, int.class, int.class, int.class);
        var underground = type.getDeclaredField("underground"); var landmass = type.getDeclaredField("landmass");
        var material = type.getDeclaredField("material");
        constructor.setAccessible(true); evaluate.setAccessible(true);
        underground.setAccessible(true); landmass.setAccessible(true); material.setAccessible(true);
        BigInteger far = BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(VerticalTerrain.TILE_BLOCKS));
        for (BigInteger base : new BigInteger[]{BigInteger.valueOf(-16), BigInteger.ZERO, far.negate(), far}) {
            var context = terrain.at(base.subtract(BigInteger.valueOf(8)), base.add(BigInteger.valueOf(7)), base.subtract(BigInteger.ONE));
            var field = constructor.newInstance(context, 64);
            var reference = new Reference(context);
            for (int y = 0; y < 67; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                evaluate.invoke(field, x, y, z, 7);
                var expected = reference.sample(x, y, z);
                assertEquals(expected.undergroundDensity(), underground.getDouble(field), "exact eight-corner underground density");
                assertEquals(expected.landmassDensity(), landmass.getDouble(field), "exact eight-corner landmass density");
                assertEquals(expected.material(), material.getDouble(field), "exact eight-corner host material");
            }
        }
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }

    private static LogicalChunkGenerator generator(String dimension) {
        if (!dimension.equals("amplified")) return DimensionGenerationProfileTest.generator(dimension);
        var lookup = WorldgenSampling.registries();
        var source = DimensionGenerationProfileTest.generator("overworld");
        var result = new LogicalChunkGenerator(source.getBiomeSource(),
                lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.AMPLIFIED),
                source.logicalDimension());
        result.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        return result;
    }

    private static ProtoChunk source(Registry<Biome> biomes, boolean markers) {
        var chunk = new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-128, 512), biomes, null);
        if (markers) for (int y = chunk.getBottomY(); y < chunk.getTopY(); y += 16) {
            chunk.setBlockState(chunk.getPos().getBlockPos(3, y + 1, 4), Blocks.STONE.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(4, y + 2, 5), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(5, y + 3, 6), Blocks.CAVE_AIR.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(6, y + 4, 7), Blocks.BEDROCK.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(7, y + 5, 8), Blocks.WATER.getDefaultState(), false);
        }
        return chunk;
    }

    private static void referenceApply(GenerationContext context, ProtoChunk chunk, Registry<Biome> biomes,
            net.minecraft.world.biome.source.util.MultiNoiseUtil.MultiNoiseSampler sampler) {
        var generator = context.generator(); var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        var band = generator.nativeStratum().physicalBand(context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        if (band.isEmpty() && !window.terrain(chunk.getBottomY()) && !window.terrain(chunk.getTopY() - 1)) return;
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ(), bottom = chunk.getBottomY();
        var field = new Reference(generator.verticalTerrain().map(context.frame().origin(), context.frame().verticalOrigin(), x0, bottom, z0));
        int nativeBottom = band.map(b -> b.minY()).orElse(bottom), nativeTop = band.map(b -> b.maxYExclusive()).orElse(bottom);
        for (int section = 0; section < chunk.getSectionArray().length; section++) {
            var target = chunk.getSection(section); int baseY = bottom + section * 16;
            for (int y = 0; y < 16; y++) {
                int py = baseY + y;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var before = target.getBlockState(x, y, z); var after = before;
                    if (before.isOf(Blocks.BEDROCK)) after = (profile == VerticalTerrain.Profile.NETHER ? Blocks.NETHERRACK
                            : profile == VerticalTerrain.Profile.END ? Blocks.OBSIDIAN : Blocks.DEEPSLATE).getDefaultState();
                    else if (window.terrain(py) && (py < nativeBottom || py >= nativeTop || before.isAir()))
                        after = field.block(profile, window, x, py - bottom, z, py);
                    if (before != after) target.setBlockState(x, y, z, after, false);
                }
            }
            if (window.terrain(baseY) || window.terrain(baseY + 15)) target.populateBiomes((bx, by, bz, ignored) -> {
                int py = by * 4;
                if (!window.terrain(py)) return target.getBiome(bx & 3, by & 3, bz & 3);
                double material = field.sample(bx * 4 - x0, py - bottom, bz * 4 - z0).material();
                return biomes.entryOf(profile == VerticalTerrain.Profile.NETHER
                        ? material > 0.22 ? BiomeKeys.BASALT_DELTAS : material < -0.22 ? BiomeKeys.SOUL_SAND_VALLEY : BiomeKeys.NETHER_WASTES
                        : material > 0.24 ? BiomeKeys.LUSH_CAVES : material < -0.24 ? BiomeKeys.DRIPSTONE_CAVES : BiomeKeys.DEEP_DARK);
            }, sampler, x0 / 4, baseY / 4, z0 / 4);
        }
        for (Heightmap.Type type : Heightmap.Type.values()) chunk.setHeightmap(type, new long[chunk.getHeightmap(type).asLongArray().length]);
        Heightmap.populateHeightmaps(chunk, java.util.EnumSet.allOf(Heightmap.Type.class));
    }

    private static final class CountingSection extends ChunkSection {
        int visits;
        CountingSection(Registry<Biome> biomes) { super(biomes); }
        @Override public BlockState getBlockState(int x, int y, int z) { visits++; return super.getBlockState(x, y, z); }
    }

    /** The accepted scalar interpolation, retained independently of the production fast path. */
    private static final class Reference {
        private record Point(int x, int y, int z) { }
        private final VerticalTerrain.Context context;
        private final Map<Point, VerticalTerrain.Sample> points = new HashMap<>();
        Reference(VerticalTerrain.Context context) { this.context = context; }
        private VerticalTerrain.Sample point(int x, int y, int z) {
            return points.computeIfAbsent(new Point(x, y, z), p -> context.sample(p.x() * 8, p.y() * 8, p.z() * 8));
        }
        VerticalTerrain.Sample sample(int x, int y, int z) {
            int ix = Math.floorDiv(x, 8), iy = Math.floorDiv(y, 8), iz = Math.floorDiv(z, 8);
            double fx = Math.floorMod(x, 8) / 8.0, fy = Math.floorMod(y, 8) / 8.0, fz = Math.floorMod(z, 8) / 8.0;
            double underground = 0, landmass = 0, material = 0;
            for (int dy = 0; dy <= 1; dy++) for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++) {
                double weight = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
                var p = point(ix + dx, iy + dy, iz + dz);
                underground += p.undergroundDensity() * weight; landmass += p.landmassDensity() * weight;
                material += p.material() * weight;
            }
            return new VerticalTerrain.Sample(underground, landmass, material);
        }

        BlockState block(VerticalTerrain.Profile profile, VerticalTerrain.Window window, int x, int y, int z, int physicalY) {
            var sample = sample(x, y, z); boolean below = window.below(physicalY);
            double density = below || profile == VerticalTerrain.Profile.NETHER ? sample.undergroundDensity() : sample.landmassDensity();
            double join = window.join(physicalY);
            if (below || profile == VerticalTerrain.Profile.NETHER) density = 0.8 * (1 - join) + density * join;
            else density *= join;
            if (density <= 0) return Blocks.AIR.getDefaultState();
            if (profile == VerticalTerrain.Profile.NETHER) {
                if (sample.material() > 0.28) return Blocks.BASALT.getDefaultState();
                if (sample.material() < -0.28) return Blocks.BLACKSTONE.getDefaultState();
                return Blocks.NETHERRACK.getDefaultState();
            }
            if (!below) {
                if (sample(x, y + 1, z).landmassDensity() <= 0) return Blocks.GRASS_BLOCK.getDefaultState();
                if (sample(x, y + 3, z).landmassDensity() <= 0) return Blocks.DIRT.getDefaultState();
            }
            return (sample.material() > 0.30 ? Blocks.TUFF : sample.material() < -0.30 ? Blocks.CALCITE : below ? Blocks.DEEPSLATE : Blocks.STONE).getDefaultState();
        }
    }
}
