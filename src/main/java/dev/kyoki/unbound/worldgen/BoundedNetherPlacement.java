package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.intprovider.BiasedToBottomIntProvider;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.util.math.intprovider.UniformIntProvider;
import net.minecraft.fluid.Fluids;
import net.minecraft.world.gen.YOffset;
import net.minecraft.world.gen.feature.SpringFeatureConfig;
import net.minecraft.world.gen.heightprovider.VeryBiasedToBottomHeightProvider;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.heightprovider.HeightProvider;
import net.minecraft.world.gen.heightprovider.UniformHeightProvider;
import net.minecraft.world.gen.placementmodifier.BiomePlacementModifier;
import net.minecraft.world.gen.placementmodifier.CountPlacementModifier;
import net.minecraft.world.gen.placementmodifier.HeightRangePlacementModifier;
import net.minecraft.world.gen.placementmodifier.SquarePlacementModifier;

/** Inspect the native placement chain once. Sampling and writes stay in the native implementation. */
public final class BoundedNetherPlacement {
    private BoundedNetherPlacement() { }

    public interface Count { IntProvider unbound$countProvider(); }
    public interface Height { HeightProvider unbound$heightProvider(); }
    public interface Biased extends Range { int unbound$inner(); }
    public interface Range {
        YOffset unbound$minOffset();
        YOffset unbound$maxOffset();
    }

    // From an in-square start the native blob tests 1,500 candidates within ±7 X/Z,
    // −11..0 Y. Including the six neighbors and the ceiling, reads stay inside
    // [−8,23] horizontally and the source height plus a 12-block halo vertically.
    static String unsupported(PlacedFeature placed, int bottom, int height) {
        var root = placed.feature().value();
        boolean spring = root.feature() == Feature.SPRING_FEATURE;
        var fireGround = NetherFirePatch.ground(placed);
        if (spring) {
            // The native spring inspects six neighbors and writes only its origin.
            // Only a still lava source with the normal zero-delay update is published.
            if (root.config().getClass() != SpringFeatureConfig.class
                    || ((SpringFeatureConfig)root.config()).state != Fluids.LAVA.getDefaultState())
                return "unverified spring fluid";
        } else if (fireGround == null && (root.feature() != Feature.GLOWSTONE_BLOB || root.config().getClass() != DefaultFeatureConfig.class))
            return "unverified glowstone implementation";
        var modifiers = placed.placementModifiers();
        if (modifiers.size() != 4 || modifiers.get(0).getClass() != CountPlacementModifier.class
                || modifiers.get(1) != SquarePlacementModifier.of()
                || modifiers.get(2).getClass() != HeightRangePlacementModifier.class
                || modifiers.get(3) != BiomePlacementModifier.of()) return "unverified Nether placement";
        var count = ((Count)modifiers.get(0)).unbound$countProvider();
        if (count.getClass() != ConstantIntProvider.class && count.getClass() != BiasedToBottomIntProvider.class
                && count.getClass() != UniformIntProvider.class) return "unverified Nether count provider";
        if (count.getMin() < 0 || count.getMin() > count.getMax() || count.getMax() > 256)
            return "Nether count outside native bounds";
        var provider = ((Height)modifiers.get(2)).unbound$heightProvider();
        boolean biased = spring && provider.getClass() == VeryBiasedToBottomHeightProvider.class;
        if (!biased && provider.getClass() != UniformHeightProvider.class) return "unverified Nether height provider";
        var range = (Range)provider;
        long min = sourceY(range.unbound$minOffset(), bottom, height);
        long max = sourceY(range.unbound$maxOffset(), bottom, height);
        if (min < 0 || min > max || max >= height) return "range outside Nether source";
        if (fireGround != null) return NetherFirePatch.unsupported(
                (net.minecraft.world.gen.feature.RandomPatchFeatureConfig)root.config(), fireGround, count.getMax(), min, max, height);
        if (biased) {
            // k <= max, l <= k-1, final draw <= l-1+inner. max alone is insufficient.
            int inner = ((Biased)range).unbound$inner();
            if (inner < 1 || max - min < inner || max - 2 + inner >= height)
                return "biased draw outside Nether source";
        }
        return null;
    }

    private static long sourceY(YOffset offset, int bottom, int height) {
        if (offset instanceof YOffset.AboveBottom above) return above.offset();
        if (offset instanceof YOffset.BelowTop below) return height - 1L - below.offset();
        if (offset instanceof YOffset.Fixed fixed) return (long)fixed.y() - bottom;
        return -1;
    }
}
