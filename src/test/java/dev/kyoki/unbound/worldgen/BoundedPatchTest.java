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
