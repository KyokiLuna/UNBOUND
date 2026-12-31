package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.world.gen.feature.*;
import net.minecraft.world.gen.placementmodifier.*;
import org.junit.jupiter.api.Test;

class BoundedPatchTest {
    @Test void freshNetherAddsTheRegisteredBlobStreamsWithoutReseedingOldOres() {
        var biome = WorldgenSampling.registries().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BIOME)
                .getOrThrow(net.minecraft.world.biome.BiomeKeys.NETHER_WASTES);
        var legacy = DimensionGenerationProfileTest.generator("nether");
        var updated = legacy.forStorage(false, true);
        var previous = ExtensionOreGeneration.discover(legacy, List.of(biome));
        var recipes = ExtensionOreGeneration.discover(updated, List.of(biome));
        assertEquals(previous, recipes.stream().filter(r -> r.placed().feature().value().feature() != Feature.GLOWSTONE_BLOB).toList());
        var blobs = recipes.stream().filter(r -> r.placed().feature().value().feature() == Feature.GLOWSTONE_BLOB).toList();
        assertEquals(List.of("minecraft:glowstone_extra", "minecraft:glowstone"), blobs.stream().map(r -> r.id().toString()).toList());
        assertNotEquals(blobs.get(0).salt(), blobs.get(1).salt());
        assertTrue(blobs.stream().allMatch(ExtensionOreGeneration.Recipe::biomeFilter));
        assertThrows(IllegalArgumentException.class, () -> legacy.forStorage(true, true));
        assertThrows(IllegalArgumentException.class, () -> DimensionGenerationProfileTest.generator("overworld").forStorage(false, true));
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
        assertNull(BoundedGlowstone.unsupported(valid, 0, 128));
        assertNull(BoundedGlowstone.unsupported(valid, -64, 192));
        var fixed = new PlacedFeature(configured, List.of(count, square, clipped, biome));
        assertNull(BoundedGlowstone.unsupported(fixed, -64, 192));
        assertNotNull(BoundedGlowstone.unsupported(fixed, -64, 176));
        var shifted = HeightRangePlacementModifier.uniform(net.minecraft.world.gen.YOffset.fixed(0),
                net.minecraft.world.gen.YOffset.belowTop(0));
        assertNotNull(BoundedGlowstone.unsupported(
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
                        valid.placementModifiers()))) assertNotNull(BoundedGlowstone.unsupported(invalid, 0, 128));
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
