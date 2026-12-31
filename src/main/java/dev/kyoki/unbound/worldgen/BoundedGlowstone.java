package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.intprovider.BiasedToBottomIntProvider;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.util.math.intprovider.UniformIntProvider;
import net.minecraft.world.gen.YOffset;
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
public final class BoundedGlowstone {
    private BoundedGlowstone() { }

    public interface Count { IntProvider unbound$countProvider(); }
    public interface Height { HeightProvider unbound$heightProvider(); }
    public interface Range {
        YOffset unbound$minOffset();
        YOffset unbound$maxOffset();
    }

    // From an in-square start the native blob tests 1,500 candidates within ±7 X/Z,
    // −11..0 Y. Including the six neighbors and the ceiling, reads stay inside
    // [−8,23] horizontally and the source height plus a 12-block halo vertically.
    static String unsupported(PlacedFeature placed, int bottom, int height) {
        var root = placed.feature().value();
        if (root.feature() != Feature.GLOWSTONE_BLOB || root.config().getClass() != DefaultFeatureConfig.class)
            return "unverified glowstone implementation";
        var modifiers = placed.placementModifiers();
        if (modifiers.size() != 4 || modifiers.get(0).getClass() != CountPlacementModifier.class
                || modifiers.get(1) != SquarePlacementModifier.of()
                || modifiers.get(2).getClass() != HeightRangePlacementModifier.class
                || modifiers.get(3) != BiomePlacementModifier.of()) return "unverified glowstone placement";
        var count = ((Count)modifiers.get(0)).unbound$countProvider();
        if (count.getClass() != ConstantIntProvider.class && count.getClass() != BiasedToBottomIntProvider.class
                && count.getClass() != UniformIntProvider.class) return "unverified glowstone count provider";
        if (count.getMin() < 0 || count.getMin() > count.getMax() || count.getMax() > 256)
            return "glowstone count outside native bounds";
        var provider = ((Height)modifiers.get(2)).unbound$heightProvider();
        if (provider.getClass() != UniformHeightProvider.class) return "unverified glowstone height provider";
        var range = (Range)provider;
        long min = sourceY(range.unbound$minOffset(), bottom, height);
        long max = sourceY(range.unbound$maxOffset(), bottom, height);
        return min >= 0 && min <= max && max < height ? null : "glowstone range outside Nether source";
    }

    private static long sourceY(YOffset offset, int bottom, int height) {
        if (offset instanceof YOffset.AboveBottom above) return above.offset();
        if (offset instanceof YOffset.BelowTop below) return height - 1L - below.offset();
        if (offset instanceof YOffset.Fixed fixed) return (long)fixed.y() - bottom;
        return -1;
    }
}
