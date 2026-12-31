package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.SimpleBlockFeatureConfig;
import net.minecraft.world.gen.placementmodifier.BlockFilterPlacementModifier;
import net.minecraft.world.gen.stateprovider.SimpleBlockStateProvider;

/** Only private extension owners with verified nested feature placements implement this marker. */
public interface PrivatePatchRegion {
    static boolean filtered(PlacedFeature child) {
        var modifiers = child.placementModifiers();
        if (modifiers.size() != 1 || modifiers.get(0).getClass() != BlockFilterPlacementModifier.class) return false;
        var feature = child.feature().value();
        return feature.feature() == Feature.SIMPLE_BLOCK && feature.config() instanceof SimpleBlockFeatureConfig config
                && config.toPlace().getClass() == SimpleBlockStateProvider.class;
    }

    static boolean place(PlacedFeature child, StructureWorldAccess world, ChunkGenerator generator,
                         Random random, BlockPos pos) {
        // This exact modifier emits the input once or never, without drawing any random numbers.
        // Keep native validity, survival and write checks on every accepted position.
        var filter = (NetherSimplePatch.Filter)child.placementModifiers().get(0);
        return filter.unbound$predicate().test(world, pos)
                && child.feature().value().generate(world, generator, random, pos);
    }
}
