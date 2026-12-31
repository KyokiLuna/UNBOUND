package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.Direction;
import net.minecraft.world.gen.blockpredicate.BlockPredicate;
import net.minecraft.world.gen.stateprovider.BlockStateProvider;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.gen.YOffset;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.world.gen.feature.*;
import net.minecraft.world.gen.placementmodifier.*;
import org.junit.jupiter.api.Test;

class BoundedPatchTest {
    @Test void freshNetherAddsTheRegisteredBlobStreamsWithoutReseedingOldOres() {
        var biome = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME)
                .getOrThrow(net.minecraft.world.biome.BiomeKeys.NETHER_WASTES);
        var legacy = DimensionGenerationProfileTest.generator("nether");
        var updated = legacy.forStorage(false, NetherExtensions.GLOWSTONE);
        var previous = ExtensionOreGeneration.discover(legacy, List.of(biome));
        var recipes = ExtensionOreGeneration.discover(updated, List.of(biome));
        assertEquals(previous, recipes.stream().filter(r -> r.placed().feature().value().feature() != Feature.GLOWSTONE_BLOB).toList());
        var blobs = recipes.stream().filter(r -> r.placed().feature().value().feature() == Feature.GLOWSTONE_BLOB).toList();
        assertEquals(List.of("minecraft:glowstone_extra", "minecraft:glowstone"), blobs.stream().map(r -> r.id().toString()).toList());
        assertNotEquals(blobs.get(0).salt(), blobs.get(1).salt());
        assertTrue(blobs.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter));
        assertThrows(IllegalArgumentException.class, () -> legacy.forStorage(true, NetherExtensions.GLOWSTONE));
        assertThrows(IllegalArgumentException.class, () -> DimensionGenerationProfileTest.generator("overworld").forStorage(false, NetherExtensions.GLOWSTONE));
    }

    @Test void freshNetherBindsNativeLavaSpringsWithoutChangingPreviousStreams() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var generator = DimensionGenerationProfileTest.generator("nether");
        var before = generator.forStorage(false, NetherExtensions.GLOWSTONE);
        var current = generator.forStorage(false, NetherExtensions.SPRINGS);
        var all = new java.util.HashSet<String>();
        for (var key : List.of(net.minecraft.world.biome.BiomeKeys.NETHER_WASTES,
                net.minecraft.world.biome.BiomeKeys.BASALT_DELTAS, net.minecraft.world.biome.BiomeKeys.CRIMSON_FOREST,
                net.minecraft.world.biome.BiomeKeys.WARPED_FOREST, net.minecraft.world.biome.BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            assertEquals(previous, actual.stream().filter(r -> r.placed().feature().value().feature() != Feature.SPRING_FEATURE).toList());
            var springs = actual.stream().filter(r -> r.placed().feature().value().feature() == Feature.SPRING_FEATURE).toList();
            int expected = key.equals(net.minecraft.world.biome.BiomeKeys.BASALT_DELTAS) ? 2 : 3;
            assertEquals(expected, springs.size(), key.toString());
            assertEquals(expected, springs.stream().map(ExtensionOreGeneration.Recipe::salt).distinct().count());
            assertTrue(springs.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter));
            for (var spring : springs) all.add(spring.id().getPath());
        }
        assertEquals(java.util.Set.of("spring_open", "spring_closed", "spring_closed_double", "spring_lava", "spring_delta"), all);
    }

    @Test void netherFireIsDiscoveredByPlacementAndPreservesPriorRecipeStreams() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var generator = DimensionGenerationProfileTest.generator("nether");
        var before = generator.forStorage(false, NetherExtensions.SPRINGS);
        var current = generator.forStorage(false, NetherExtensions.FIRE);
        for (var key : List.of(BiomeKeys.NETHER_WASTES, BiomeKeys.BASALT_DELTAS, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            var added = actual.stream().filter(r -> !previous.contains(r)).toList();
            assertEquals(previous, actual.stream().filter(r -> !added.contains(r)).toList());
            assertTrue(added.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter));
            var keys = added.stream().map(r -> r.id().getPath()).collect(java.util.stream.Collectors.toSet());
            var expected = new java.util.HashSet<String>();
            for (var step : current.getGenerationSettings(source.get(0)).getFeatures()) for (var entry : step)
                entry.getKey().map(k -> k.getValue().getPath()).filter(id -> id.equals("patch_fire")
                        || id.equals("patch_soul_fire")).ifPresent(expected::add);
            assertFalse(expected.isEmpty(), key.toString());
            assertEquals(expected, keys, key.toString());
            assertEquals(expected.size(), added.stream().map(ExtensionOreGeneration.Recipe::salt).distinct().count());
        }
    }

    @Test void mushroomRevisionAddsOnlyAssignedStreamsAndRetainsEveryOldSalt() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var generator = DimensionGenerationProfileTest.generator("nether");
        var before = generator.forStorage(false, NetherExtensions.FIRE);
        var current = generator.forStorage(false, NetherExtensions.MUSHROOMS);
        for (var key : List.of(BiomeKeys.NETHER_WASTES, BiomeKeys.BASALT_DELTAS, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            assertEquals(previous, actual.stream().filter(r -> !r.mushroom()).toList());
            var added = actual.stream().filter(ExtensionOreGeneration.Recipe::mushroom).toList();
            var expected = new java.util.HashSet<String>();
            for (var step : current.getGenerationSettings(source.get(0)).getFeatures()) for (var entry : step)
                entry.getKey().map(k -> k.getValue().getPath()).filter(id -> id.contains("_mushroom_")).ifPresent(expected::add);
            if (key == BiomeKeys.NETHER_WASTES) assertEquals(4, expected.size());
            assertEquals(expected, added.stream().map(r -> r.id().getPath()).collect(java.util.stream.Collectors.toSet()));
            assertEquals(expected.size(), added.stream().map(ExtensionOreGeneration.Recipe::salt).distinct().count());
            assertTrue(added.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter));
        }
    }

    @Test void mushroomProofChecksExactFilterReachHeightAndLighting() {
        WorldgenSampling.registries();
        var range = HeightRangePlacementModifier.uniform(YOffset.aboveBottom(0), YOffset.belowTop(0));
        var motion = HeightmapPlacementModifier.of(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING);
        var air = BlockPredicate.IS_AIR;
        for (var y : List.of(range, motion)) {
            var patch = mushroom(Blocks.BROWN_MUSHROOM, air, 16, 15, 4096, y);
            assertNull(BoundedNetherPlacement.unsupportedMushroom(patch, -64, 128, false));
            assertNotNull(BoundedNetherPlacement.unsupportedMushroom(patch, -64, 128, true));
        }
        for (var bad : List.of(mushroom(Blocks.RED_MUSHROOM, BlockPredicate.IS_AIR_OR_WATER, 7, 3, 96, range),
                mushroom(Blocks.RED_MUSHROOM, BlockPredicate.matchingBlocks(Direction.DOWN.getVector(), Blocks.AIR), 7, 3, 96, motion),
                mushroom(Blocks.RED_MUSHROOM, air, 17, 3, 96, range),
                mushroom(Blocks.RED_MUSHROOM, air, 7, 16, 96, motion),
                mushroom(Blocks.RED_MUSHROOM, air, 7, 3, 4097, motion),
                mushroom(Blocks.RED_MUSHROOM, air, 7, 3, 96, HeightmapPlacementModifier.of(net.minecraft.world.Heightmap.Type.WORLD_SURFACE)),
                mushroom(Blocks.RED_MUSHROOM, air, 7, 3, 96, HeightRangePlacementModifier.uniform(YOffset.fixed(-65), YOffset.fixed(63))),
                mushroom(Blocks.CRIMSON_FUNGUS, air, 7, 3, 96, motion)))
            assertNotNull(BoundedNetherPlacement.unsupportedMushroom(bad, -64, 128, false));
    }

    @Test void nativeFloraAddsOnlyTheAssignedRootAndLayerStreams() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var generator = DimensionGenerationProfileTest.generator("nether");
        var before = generator.forStorage(false, NetherExtensions.MUSHROOMS);
        var current = generator.forStorage(false, NetherExtensions.FLORA);
        for (var key : List.of(BiomeKeys.NETHER_WASTES, BiomeKeys.BASALT_DELTAS, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            var additions = actual.stream().filter(r -> !previous.contains(r)).toList();
            assertEquals(previous, actual.stream().filter(r -> !additions.contains(r)).toList());
            var expected = key == BiomeKeys.CRIMSON_FOREST ? java.util.Set.of("crimson_forest_vegetation")
                    : key == BiomeKeys.WARPED_FOREST ? java.util.Set.of("warped_forest_vegetation", "nether_sprouts")
                    : key == BiomeKeys.SOUL_SAND_VALLEY ? java.util.Set.of("patch_crimson_roots") : java.util.Set.of();
            assertEquals(expected, additions.stream().map(r -> r.id().getPath()).collect(java.util.stream.Collectors.toSet()));
            assertEquals(expected.size(), additions.stream().map(ExtensionOreGeneration.Recipe::salt).distinct().count());
            assertTrue(additions.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter));
        }
    }

    @Test void rejectUnsafeDeltaGraphsBeforeAttemptingGeneration() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.PLACED_FEATURE);
        var pool = lookup.getOrThrow(NetherPlacedFeatures.DELTA).value();
        var column = lookup.getOrThrow(NetherPlacedFeatures.LARGE_BASALT_COLUMNS).value();
        var blob = lookup.getOrThrow(NetherPlacedFeatures.BASALT_BLOBS).value();
        var one = ConstantIntProvider.create(1);
        var large = ConstantIntProvider.create(16);
        var excessive = List.<PlacementModifier>of(CountMultilayerPlacementModifier.of(256), BiomePlacementModifier.of());
        for (var bad : List.of(new PlacedFeature(pool.feature(), List.of()),
                new PlacedFeature(pool.feature(), excessive), new PlacedFeature(column.feature(), excessive),
                new PlacedFeature(column.feature(), blob.placementModifiers()),
                new PlacedFeature(blob.feature(), pool.placementModifiers()),
                new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.DELTA_FEATURE,
                        new DeltaFeatureConfig(Blocks.WATER.getDefaultState(), Blocks.MAGMA_BLOCK.getDefaultState(), one, one))),
                        pool.placementModifiers()),
                new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.DELTA_FEATURE,
                        new DeltaFeatureConfig(Blocks.LAVA.getDefaultState(), Blocks.MAGMA_BLOCK.getDefaultState(), large, one))),
                        pool.placementModifiers()),
                new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.BASALT_COLUMNS,
                        new BasaltColumnsFeatureConfig(large, one))), column.placementModifiers()),
                new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.NETHERRACK_REPLACE_BLOBS,
                        new ReplaceBlobsFeatureConfig(Blocks.NETHERRACK.getDefaultState(), Blocks.CHEST.getDefaultState(), one))),
                        blob.placementModifiers()),
                new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.NETHERRACK_REPLACE_BLOBS,
                        new ReplaceBlobsFeatureConfig(Blocks.NETHERRACK.getDefaultState(), Blocks.BLACKSTONE.getDefaultState(), large))),
                        blob.placementModifiers())))
            assertNotNull(NetherDeltas.unsupported(bad, 0, 128));
    }

    @Test void bothHugeFungiUseNativeLayersAndPreserveTheEarlierPlan() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var raw = DimensionGenerationProfileTest.generator("nether");
        var before = raw.forStorage(false, NetherExtensions.VINES);
        var current = raw.forStorage(false, NetherExtensions.FUNGI);
        for (var key : List.of(BiomeKeys.NETHER_WASTES, BiomeKeys.BASALT_DELTAS, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            var additions = actual.stream().filter(r -> !previous.contains(r)).toList();
            assertEquals(previous, actual.stream().filter(r -> !additions.contains(r)).toList());
            boolean crimson = key == BiomeKeys.CRIMSON_FOREST;
            assertEquals(crimson || key == BiomeKeys.WARPED_FOREST ? 1 : 0, additions.size(), key.toString());
            for (var recipe : additions) {
                assertEquals(crimson ? "minecraft:crimson_fungi" : "minecraft:warped_fungi", recipe.id().toString());
                assertTrue(recipe.scansSurface() && recipe.biomeFilter() && recipe.writesAir());
                assertEquals(crimson, recipe.vines());
                var placed = recipe.placed();
                assertNull(NetherFlora.unsupportedFungus(placed, 0, 128));
                assertNotNull(NetherFlora.unsupportedFungus(placed, -64, 128));
                var cfg = (HugeFungusFeatureConfig)placed.feature().value().config();
                for (var bad : List.of(
                        new HugeFungusFeatureConfig(cfg.validBaseBlock, cfg.stemState, cfg.hatState,
                                cfg.decorationState, cfg.replaceableBlocks, true),
                        new HugeFungusFeatureConfig(cfg.validBaseBlock, cfg.stemState, cfg.hatState,
                                Blocks.CHEST.getDefaultState(), cfg.replaceableBlocks, false),
                        new HugeFungusFeatureConfig(cfg.validBaseBlock, cfg.stemState, cfg.hatState,
                                cfg.decorationState, BlockPredicate.matchingBlocks(Direction.DOWN.getVector(), Blocks.STONE), false),
                        new HugeFungusFeatureConfig(cfg.validBaseBlock, cfg.stemState, cfg.hatState,
                                cfg.decorationState, BlockPredicate.not(BlockPredicate.IS_AIR), false))) {
                    var candidate = new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.HUGE_FUNGUS, bad)),
                            placed.placementModifiers());
                    assertNotNull(NetherFlora.unsupportedFungus(candidate, 0, 128));
                }
                assertNotNull(NetherFlora.unsupportedFungus(new PlacedFeature(placed.feature(),
                        List.of(CountMultilayerPlacementModifier.of(8))), 0, 128));
                assertNotNull(NetherFlora.unsupportedFungus(new PlacedFeature(placed.feature(),
                        List.of(CountMultilayerPlacementModifier.of(256), BiomePlacementModifier.of())), 0, 128));
            }
        }
    }

    @Test void twistingVinesCheckFloorSearchWritesAndDoubledHaloHeight() {
        var placements = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.PLACED_FEATURE);
        var nativeVines = placements.getOrThrow(NetherPlacedFeatures.TWISTING_VINES).value();
        assertNull(BoundedNetherPlacement.unsupportedTwisting(nativeVines, -64, 128));
        assertNotNull(BoundedNetherPlacement.unsupportedVines(nativeVines, -64, 128));
        assertNotNull(BoundedNetherPlacement.unsupportedTwisting(placements.getOrThrow(NetherPlacedFeatures.WEEPING_VINES).value(), 0, 128));
        var mods = nativeVines.placementModifiers();
        assertNotNull(BoundedNetherPlacement.unsupportedTwisting(
                new PlacedFeature(nativeVines.feature(), mods.subList(0, 3)), 0, 128));
        for (var config : List.of(new TwistingVinesFeatureConfig(17, 4, 8), new TwistingVinesFeatureConfig(8, 129, 8),
                new TwistingVinesFeatureConfig(8, 4, 9), new TwistingVinesFeatureConfig(0, 1, 1))) {
            var feature = new ConfiguredFeature<>(Feature.TWISTING_VINES, config);
            assertNotNull(BoundedNetherPlacement.unsupportedTwisting(new PlacedFeature(RegistryEntry.of(feature), mods), 0, 128));
        }
        var excessive = new PlacedFeature(nativeVines.feature(),
                List.of(CountPlacementModifier.of(65), mods.get(1), mods.get(2), mods.get(3)));
        assertNotNull(BoundedNetherPlacement.unsupportedTwisting(excessive, 0, 128));
        assertNotNull(BoundedNetherPlacement.unsupportedTwisting(nativeVines, 0, 1024));
    }

    @Test void vinesRequireTheNativeGraphFullSourceBoundsAndFiniteWork() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var raw = DimensionGenerationProfileTest.generator("nether");
        var before = raw.forStorage(false, NetherExtensions.PILLARS);
        var current = raw.forStorage(false, NetherExtensions.VINES);
        for (var key : List.of(BiomeKeys.NETHER_WASTES, BiomeKeys.BASALT_DELTAS, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            assertEquals(previous, actual.stream().filter(r -> !r.vines()).toList());
            var vines = actual.stream().filter(ExtensionOreGeneration.Recipe::vines).toList();
            assertEquals(key.equals(BiomeKeys.CRIMSON_FOREST) ? 1 : 0, vines.size());
            for (var recipe : vines) {
                assertEquals("minecraft:weeping_vines", recipe.id().toString());
                assertEquals(9, recipe.step());
                assertTrue(recipe.biomeFilter() && recipe.writesAir());
                assertNull(BoundedNetherPlacement.unsupportedVines(recipe.placed(), -64, 128));
                assertNotNull(BoundedNetherPlacement.unsupportedPillar(recipe.placed(), -64, 128));
                assertNotNull(BoundedNetherPlacement.unsupported(recipe.placed(), -64, 128));
                var config = recipe.placed().feature();
                var square = SquarePlacementModifier.of();
                var count = CountPlacementModifier.of(10);
                var range = HeightRangePlacementModifier.uniform(YOffset.aboveBottom(0), YOffset.belowTop(0));
                var biome = BiomePlacementModifier.of();
                for (var bad : List.of(new PlacedFeature(config, List.of(count, square, range)),
                        new PlacedFeature(config, List.of(CountPlacementModifier.of(35), square, range, biome)),
                        new PlacedFeature(config, List.of(square, count, range, biome)),
                        new PlacedFeature(config, List.of(count, square,
                                HeightRangePlacementModifier.uniform(YOffset.fixed(-64), YOffset.fixed(64)), biome)),
                        new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.BASALT_PILLAR,
                                DefaultFeatureConfig.INSTANCE)), recipe.placed().placementModifiers())))
                    assertNotNull(BoundedNetherPlacement.unsupportedVines(bad, -64, 128));
            }
        }
    }

    @Test void nativePillarsRetainPriorPlacementOrderAndOnlyBindInAssignedBiomes() {
        var registry = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME);
        var raw = DimensionGenerationProfileTest.generator("nether");
        var before = raw.forStorage(false, NetherExtensions.FLORA);
        var current = raw.forStorage(false, NetherExtensions.PILLARS);
        for (var key : List.of(BiomeKeys.NETHER_WASTES, BiomeKeys.BASALT_DELTAS, BiomeKeys.CRIMSON_FOREST,
                BiomeKeys.WARPED_FOREST, BiomeKeys.SOUL_SAND_VALLEY)) {
            var source = List.of(registry.getOrThrow(key));
            var previous = ExtensionOreGeneration.discover(before, source);
            var actual = ExtensionOreGeneration.discover(current, source);
            var pillars = actual.stream().filter(r -> r.placed().feature().value().feature() == Feature.BASALT_PILLAR).toList();
            assertEquals(previous, actual.stream().filter(r -> !pillars.contains(r)).toList());
            assertEquals(key.equals(BiomeKeys.SOUL_SAND_VALLEY) ? 1 : 0, pillars.size(), key.toString());
            for (var recipe : pillars) {
                assertEquals("minecraft:basalt_pillar", recipe.id().toString());
                assertEquals(2, recipe.step());
                assertTrue(recipe.biomeFilter());
                assertTrue(recipe.writesAir());
            }
        }
    }

    @Test void pillarProofRequiresTheNativeGraphAndBoundsShaftAndFootingWork() {
        WorldgenSampling.registries();
        RegistryEntry<ConfiguredFeature<?, ?>> pillar = RegistryEntry.of(new ConfiguredFeature<>(
                Feature.BASALT_PILLAR, DefaultFeatureConfig.INSTANCE));
        var count = CountPlacementModifier.of(10);
        var square = SquarePlacementModifier.of();
        var range = HeightRangePlacementModifier.uniform(YOffset.aboveBottom(0), YOffset.belowTop(0));
        var biome = BiomePlacementModifier.of();
        var good = new PlacedFeature(pillar, List.of(count, square, range, biome));
        assertNull(BoundedNetherPlacement.unsupportedPillar(good, -64, 128));
        assertNotNull(BoundedNetherPlacement.unsupportedPillar(new PlacedFeature(RegistryEntry.of(
                new ConfiguredFeature<>(Feature.GLOWSTONE_BLOB, DefaultFeatureConfig.INSTANCE)),
                good.placementModifiers()), -64, 128));
        for (var bad : List.of(new PlacedFeature(pillar, List.of(count, square, range)),
                new PlacedFeature(pillar, List.of(square, count, range, biome)),
                new PlacedFeature(pillar, List.of(CountPlacementModifier.of(256), square, range, biome)),
                new PlacedFeature(pillar, List.of(count, square,
                        HeightRangePlacementModifier.uniform(YOffset.fixed(-65), YOffset.fixed(63)), biome))))
            assertNotNull(BoundedNetherPlacement.unsupportedPillar(bad, -64, 128));
    }

    @Test void verifyEveryWeightedOutcomeAndRejectUnsafePlantFootprints() {
        WorldgenSampling.registries();
        var pool = net.minecraft.util.collection.DataPool.<net.minecraft.block.BlockState>builder()
                .add(Blocks.WARPED_FUNGUS.getDefaultState(), 99);
        var accepted = new net.minecraft.world.gen.stateprovider.WeightedBlockStateProvider(pool);
        var unsafe = new net.minecraft.world.gen.stateprovider.WeightedBlockStateProvider(
                pool.add(Blocks.CHEST.getDefaultState(), 1));
        var simple = BlockStateProvider.of(Blocks.NETHER_SPROUTS);
        assertNull(NetherFlora.unsupportedLayer(layered(accepted, 8, 4, 6), 128));
        assertNull(NetherFlora.unsupportedLayer(layered(simple, 8, 4, 6), 128));
        for (var bad : List.of(layered(unsafe, 8, 4, 6), layered(simple, 18, 4, 1),
                layered(simple, 8, 17, 1), layered(simple, 0, 4, 1), layered(simple, 8, 4, 256),
                layered(BlockStateProvider.of(Blocks.BROWN_MUSHROOM), 8, 4, 1)))
            assertNotNull(NetherFlora.unsupportedLayer(bad, 128));
        var range = HeightRangePlacementModifier.uniform(YOffset.aboveBottom(0), YOffset.belowTop(0));
        var cfg = fire(Blocks.CRIMSON_ROOTS, BlockPredicate.IS_AIR, 7, 3, 96).feature();
        var good = new PlacedFeature(cfg, List.of(range, BiomePlacementModifier.of()));
        assertNull(NetherFlora.unsupportedRoots(good, 0, 128));
        for (var bad : List.of(new PlacedFeature(cfg, List.of(range)),
                new PlacedFeature(cfg, List.of(range, range, BiomePlacementModifier.of())),
                new PlacedFeature(cfg, List.of(HeightRangePlacementModifier.uniform(YOffset.fixed(-1), YOffset.fixed(1)),
                        BiomePlacementModifier.of())),
                new PlacedFeature(fire(Blocks.CRIMSON_ROOTS, BlockPredicate.IS_AIR_OR_WATER, 7, 3, 96).feature(), good.placementModifiers()),
                new PlacedFeature(fire(Blocks.CRIMSON_ROOTS, BlockPredicate.IS_AIR, 7, 16, 96).feature(), good.placementModifiers())))
            assertNotNull(NetherFlora.unsupportedRoots(bad, 0, 128));
    }

    private static PlacedFeature layered(BlockStateProvider states, int width, int height, int count) {
        var cfg = new NetherForestVegetationFeatureConfig(states, width, height);
        return new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.NETHER_FOREST_VEGETATION, cfg)),
                List.of(CountMultilayerPlacementModifier.of(count), BiomePlacementModifier.of()));
    }

    private static PlacedFeature mushroom(net.minecraft.block.Block block, BlockPredicate predicate, int spread, int y,
                                           int tries, PlacementModifier height) {
        return new PlacedFeature(fire(block, predicate, spread, y, tries).feature(),
                List.of(RarityFilterPlacementModifier.of(1), SquarePlacementModifier.of(), height, BiomePlacementModifier.of()));
    }

    private static PlacedFeature fire(net.minecraft.block.Block block, BlockPredicate predicate, int spread, int y, int tries) {
        var child = PlacedFeatures.createEntry(Feature.SIMPLE_BLOCK,
                new SimpleBlockFeatureConfig(BlockStateProvider.of(block)), predicate);
        var cfg = new RandomPatchFeatureConfig(tries, spread, y, child);
        return new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.RANDOM_PATCH, cfg)),
                List.of(CountPlacementModifier.of(5), SquarePlacementModifier.of(),
                        HeightRangePlacementModifier.uniform(YOffset.aboveBottom(4), YOffset.belowTop(4)),
                        BiomePlacementModifier.of()));
    }

    @Test void requireAirAndExactGroundAndBoundEveryFireAttemptInsideTheRegion() {
        WorldgenSampling.registries();
        var air = BlockPredicate.matchingBlocks(Blocks.AIR);
        var host = BlockPredicate.matchingBlocks(Direction.DOWN.getVector(), Blocks.NETHERRACK);
        var valid = BlockPredicate.bothOf(air, host);
        assertNull(BoundedNetherPlacement.unsupported(fire(Blocks.FIRE, valid, 7, 3, 96), -64, 128));
        assertNull(BoundedNetherPlacement.unsupported(fire(Blocks.SOUL_FIRE, BlockPredicate.bothOf(air,
                BlockPredicate.matchingBlocks(Direction.DOWN.getVector(), Blocks.SOUL_SOIL)), 7, 3, 96), 0, 128));
        for (var bad : List.of(fire(Blocks.FIRE, host, 7, 3, 96), fire(Blocks.FIRE, air, 7, 3, 96),
                fire(Blocks.FIRE, BlockPredicate.eitherOf(air, host), 7, 3, 96),
                fire(Blocks.FIRE, BlockPredicate.bothOf(air, BlockPredicate.matchingBlocks(Direction.UP.getVector(), Blocks.NETHERRACK)), 7, 3, 96),
                fire(Blocks.FIRE, BlockPredicate.bothOf(BlockPredicate.IS_AIR_OR_WATER, host), 7, 3, 96),
                fire(Blocks.SOUL_FIRE, valid, 7, 3, 96), fire(Blocks.LAVA, valid, 7, 3, 96),
                fire(Blocks.FIRE, valid, 17, 3, 96), fire(Blocks.FIRE, valid, 7, 4, 96),
                fire(Blocks.FIRE, valid, 7, 3, 0), fire(Blocks.FIRE, valid, 7, 3, 10000)))
            assertNotNull(BoundedNetherPlacement.unsupported(bad, 0, 128));
    }

    @Test void boundBiasedSpringHeightByActualLastDrawAndRejectWater() {
        WorldgenSampling.registries();
        var blocks = net.minecraft.registry.entry.RegistryEntryList.of(Blocks.NETHERRACK.getRegistryEntry());
        var count = CountPlacementModifier.of(1);
        var height = net.minecraft.world.gen.heightprovider.VeryBiasedToBottomHeightProvider.create(
                net.minecraft.world.gen.YOffset.getBottom(), net.minecraft.world.gen.YOffset.belowTop(0), 8);
        for (var fluid : List.of(net.minecraft.fluid.Fluids.LAVA, net.minecraft.fluid.Fluids.WATER)) {
            var config = new SpringFeatureConfig(fluid.getDefaultState(), true, 4, 1, blocks);
            RegistryEntry<ConfiguredFeature<?, ?>> root = RegistryEntry.of(new ConfiguredFeature<>(Feature.SPRING_FEATURE, config));
            var biased = new PlacedFeature(root, List.of(count, SquarePlacementModifier.of(),
                    HeightRangePlacementModifier.of(height), BiomePlacementModifier.of()));
            assertNotNull(BoundedNetherPlacement.unsupported(biased, 0, 128));
            var valid = new PlacedFeature(root, List.of(count, SquarePlacementModifier.of(),
                    HeightRangePlacementModifier.uniform(net.minecraft.world.gen.YOffset.getBottom(),
                            net.minecraft.world.gen.YOffset.belowTop(0)), BiomePlacementModifier.of()));
            assertEquals(fluid == net.minecraft.fluid.Fluids.LAVA, BoundedNetherPlacement.unsupported(valid, 0, 128) == null);
        }
    }

    @Test void validateTheEntireBlobChainBeforeSamplingAnyProvider() {
        WorldgenSampling.registries();
        RegistryEntry<ConfiguredFeature<?, ?>> configured = RegistryEntry.of(new ConfiguredFeature<>(Feature.GLOWSTONE_BLOB, DefaultFeatureConfig.INSTANCE));
        var square = SquarePlacementModifier.of();
        var biome = BiomePlacementModifier.of();
        var range = HeightRangePlacementModifier.uniform(net.minecraft.world.gen.YOffset.aboveBottom(0),
                net.minecraft.world.gen.YOffset.belowTop(0));
        var clipped = HeightRangePlacementModifier.uniform(net.minecraft.world.gen.YOffset.fixed(-1),
                net.minecraft.world.gen.YOffset.fixed(127));
        var count = CountPlacementModifier.of(10);
        var valid = new PlacedFeature(configured, List.of(count, square, range, biome));
        assertNull(BoundedNetherPlacement.unsupported(valid, 0, 128));
        assertNull(BoundedNetherPlacement.unsupported(valid, -64, 192));
        var fixed = new PlacedFeature(configured, List.of(count, square, clipped, biome));
        assertNull(BoundedNetherPlacement.unsupported(fixed, -64, 192));
        assertNotNull(BoundedNetherPlacement.unsupported(fixed, -64, 176));
        var shifted = HeightRangePlacementModifier.uniform(net.minecraft.world.gen.YOffset.fixed(0),
                net.minecraft.world.gen.YOffset.belowTop(0));
        assertNotNull(BoundedNetherPlacement.unsupported(
                new PlacedFeature(configured, List.of(count, square, shifted, biome)), 16, 128));
        var foreign = new net.minecraft.util.math.intprovider.IntProvider() {
            @Override public int get(net.minecraft.util.math.random.Random random) { throw new AssertionError("sampled"); }
            @Override public int getMin() { throw new AssertionError("inspected"); }
            @Override public int getMax() { throw new AssertionError("inspected"); }
            @Override public net.minecraft.util.math.intprovider.IntProviderType<?> getType() { throw new AssertionError("dispatched"); }
        };
        for (var invalid : List.of(
                new PlacedFeature(configured, List.of(CountPlacementModifier.of(foreign), square, range, biome)),
                new PlacedFeature(configured, List.of(CountPlacementModifier.of(257), square, range, biome)),
                new PlacedFeature(configured, List.of(count, square, clipped, biome)),
                new PlacedFeature(configured, List.of(count, square, square, biome)),
                new PlacedFeature(configured, List.of(count, square, range)),
                new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.BASALT_PILLAR, DefaultFeatureConfig.INSTANCE)),
                        valid.placementModifiers()))) assertNotNull(BoundedNetherPlacement.unsupported(invalid, 0, 128));
    }

    private static PlacedFeature patch(int xz, int y, EmeraldOreFeatureConfig config,
                                       List<PlacementModifier> nested, PlacementModifier... outer) {
        var replacement = new ConfiguredFeature<>(Feature.REPLACE_SINGLE_BLOCK, config);
        var child = new PlacedFeature(RegistryEntry.of(replacement), nested);
        var patch = new RandomPatchFeatureConfig(128, xz, y, RegistryEntry.of(child));
        return new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.RANDOM_PATCH, patch)), List.of(outer));
    }

    @Test void boundAllWritesFromTheWholePlacementChainBeforeExecutingAnything() {
        WorldgenSampling.registries();
        var config = new EmeraldOreFeatureConfig(Blocks.STONE.getDefaultState(), Blocks.DIAMOND_BLOCK.getDefaultState());
        var square = SquarePlacementModifier.of();
        var biome = BiomePlacementModifier.of();
        assertNull(BoundedPatch.unsupported(patch(16, 0, config, List.of(), square, biome)));
        assertNotNull(BoundedPatch.unsupported(patch(17, 0, config, List.of(), square, biome)));
        assertNotNull(BoundedPatch.unsupported(patch(1, 1, config, List.of(), biome)));
        assertNotNull(BoundedPatch.unsupported(patch(16, 0, config, List.of(square), biome)));
        assertNotNull(BoundedPatch.unsupported(patch(16, 0, config, List.of(), square, square, biome)));
        assertNotNull(BoundedPatch.unsupported(patch(1, 0, config, List.of(), CountPlacementModifier.of(2))));
    }

    @Test void refuseAirReplacementBlockEntitiesAndCustomRuleImplementations() {
        WorldgenSampling.registries();
        var air = new EmeraldOreFeatureConfig(Blocks.AIR.getDefaultState(), Blocks.STONE.getDefaultState());
        var chest = new EmeraldOreFeatureConfig(Blocks.STONE.getDefaultState(), Blocks.CHEST.getDefaultState());
        var custom = new BlockMatchRuleTest(Blocks.STONE) {
            @Override public boolean test(net.minecraft.block.BlockState state, net.minecraft.util.math.random.Random random) {
                throw new AssertionError("discovery executed untrusted code");
            }
        };
        var unsafe = new EmeraldOreFeatureConfig(List.of(OreFeatureConfig.createTarget(custom, Blocks.STONE.getDefaultState())));
        for (var config : List.of(air, chest, unsafe))
            assertNotNull(BoundedPatch.unsupported(patch(4, 0, config, List.of())));
    }
}
