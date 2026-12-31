package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.intprovider.BiasedToBottomIntProvider;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.util.math.intprovider.UniformIntProvider;
import net.minecraft.fluid.Fluids;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.YOffset;
import net.minecraft.world.gen.feature.RandomPatchFeatureConfig;
import net.minecraft.world.gen.placementmodifier.HeightmapPlacementModifier;
import net.minecraft.world.gen.placementmodifier.RarityFilterPlacementModifier;
import net.minecraft.world.gen.feature.SpringFeatureConfig;
import net.minecraft.world.gen.feature.TwistingVinesFeatureConfig;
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

    public interface Rarity { int unbound$chance(); }
    public interface Surface { Heightmap.Type unbound$heightmap(); }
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
        return counted(placed, bottom, height, null);
    }

    static String unsupportedPillar(PlacedFeature placed, int bottom, int height) {
        return counted(placed, bottom, height, Feature.BASALT_PILLAR);
    }

    static String unsupportedVines(PlacedFeature placed, int bottom, int height) {
        return counted(placed, bottom, height, Feature.WEEPING_VINES);
    }

    static String unsupportedTwisting(PlacedFeature placed, int bottom, int height) {
        return counted(placed, bottom, height, Feature.TWISTING_VINES);
    }

    private static String counted(PlacedFeature placed, int bottom, int height, Feature<?> expected) {
        var root = placed.feature().value();
        boolean spring = root.feature() == Feature.SPRING_FEATURE;
        var fireGround = NetherSimplePatch.ground(placed);
        if (expected != null) {
            var type = expected == Feature.TWISTING_VINES ? TwistingVinesFeatureConfig.class : DefaultFeatureConfig.class;
            if (root.feature() != expected || root.config().getClass() != type)
                return "unverified Nether feature implementation";
        } else if (spring) {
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
        if (expected == Feature.TWISTING_VINES) {
            var config = (TwistingVinesFeatureConfig)root.config();
            // The first floor probe must be inside the source. A floor at its top
            // can start a doubled strand one block above the last source cell.
            int width = config.spreadWidth();
            if (width < 1 || width > 16 || config.spreadHeight() < 1 || config.spreadHeight() > height
                    || config.maxHeight() < 1 || config.maxHeight() > NetherVines.RISING / 2)
                return "twisting vine outside private bounds";
            long attempts = (long)count.getMax() * width * width;
            if (attempts * height > 524288 || attempts * 2 * config.maxHeight() > 65536)
                return "twisting vine search or write budget";
        }
        if (expected == Feature.WEEPING_VINES) {
            // One wart origin, 200 wart attempts and 100 downward strands of up to 17 cells.
            if (count.getMax() * (201 + 100 * NetherVines.LENGTH) > 65536) return "vine write budget";
        }
        if (expected == Feature.BASALT_PILLAR) {
            // The native shaft stops at the private height limit. Each row writes at most
            // five blocks, then four arms and a 7x7 footing with at most three downward
            // steps per cell. Its horizontal reach is [-3,18] from an in-square start.
            long rows = max + 1 + ExtensionOreGeneration.SECTION_HALO;
            if (count.getMax() * (5 * rows + 4 + 49) > 65536) return "pillar write budget";
        }
        if (fireGround != null) return NetherSimplePatch.unsupported(
                (net.minecraft.world.gen.feature.RandomPatchFeatureConfig)root.config(), fireGround, count.getMax(), min, max, height);
        if (biased) {
            // k <= max, l <= k-1, final draw <= l-1+inner. max alone is insufficient.
            int inner = ((Biased)range).unbound$inner();
            if (inner < 1 || max - min < inner || max - 2 + inner >= height)
                return "biased draw outside Nether source";
        }
        return null;
    }

    static String unsupportedMushroom(PlacedFeature placed, int bottom, int height, boolean skyLight) {
        if (!NetherSimplePatch.mushroom(placed)) return "unverified mushroom output";
        if (skyLight) return "unverified mushroom placement in a skylit dimension";
        var config = (RandomPatchFeatureConfig)placed.feature().value().config();
        if (!NetherSimplePatch.airOnly(config)) return "unverified mushroom filter";
        if (config.tries() < 1 || config.tries() > 4096) return "mushroom patch work budget";
        // At the lower limit the floor read takes one more block. At the upper limit
        // motion blocking can return the first position ABOVE the source band.
        if (config.xzSpread() < 0 || config.xzSpread() > 16 || config.ySpread() < 0
                || config.ySpread() >= ExtensionOreGeneration.SECTION_HALO) return "mushroom patch reach";
        var modifiers = placed.placementModifiers();
        if (modifiers.size() != 4 || modifiers.get(0).getClass() != RarityFilterPlacementModifier.class
                || ((Rarity)modifiers.get(0)).unbound$chance() <= 0 || modifiers.get(1) != SquarePlacementModifier.of()
                || modifiers.get(3) != BiomePlacementModifier.of()) return "unverified mushroom placement";
        var vertical = modifiers.get(2);
        if (vertical.getClass() == HeightmapPlacementModifier.class)
            return ((Surface)vertical).unbound$heightmap() == Heightmap.Type.MOTION_BLOCKING
                    ? null : "unverified mushroom heightmap";
        return uniformSourceRange(vertical, bottom, height);
    }

    static String uniformSourceRange(net.minecraft.world.gen.placementmodifier.PlacementModifier vertical, int bottom, int height) {
        if (vertical.getClass() != HeightRangePlacementModifier.class
                || ((Height)vertical).unbound$heightProvider().getClass() != UniformHeightProvider.class)
            return "unverified uniform source height provider";
        var range = (Range)((Height)vertical).unbound$heightProvider();
        long min = sourceY(range.unbound$minOffset(), bottom, height);
        long max = sourceY(range.unbound$maxOffset(), bottom, height);
        return min < 0 || min > max || max >= height ? "range outside Nether source" : null;
    }

    private static long sourceY(YOffset offset, int bottom, int height) {
        if (offset instanceof YOffset.AboveBottom above) return above.offset();
        if (offset instanceof YOffset.BelowTop below) return height - 1L - below.offset();
        if (offset instanceof YOffset.Fixed fixed) return (long)fixed.y() - bottom;
        return -1;
    }
}
