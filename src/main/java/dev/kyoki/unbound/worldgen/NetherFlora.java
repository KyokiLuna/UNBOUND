package dev.kyoki.unbound.worldgen;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.collection.DataPool;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.NetherForestVegetationFeatureConfig;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomPatchFeatureConfig;
import net.minecraft.world.gen.placementmodifier.BiomePlacementModifier;
import net.minecraft.world.gen.placementmodifier.CountMultilayerPlacementModifier;
import net.minecraft.world.gen.stateprovider.BlockStateProvider;
import net.minecraft.world.gen.stateprovider.SimpleBlockStateProvider;
import net.minecraft.world.gen.stateprovider.WeightedBlockStateProvider;

/** Certify bounded vegetation from its configured graph. Native features own every random draw. */
public final class NetherFlora {
    private NetherFlora() { }
    public interface Layers { IntProvider unbound$layers(); }
    public interface States { DataPool<BlockState> unbound$states(); }

    static boolean roots(PlacedFeature placed) {
        var state = NetherSimplePatch.output(placed);
        return state == Blocks.CRIMSON_ROOTS.getDefaultState() || state == Blocks.WARPED_ROOTS.getDefaultState();
    }

    static String unsupportedRoots(PlacedFeature placed, int bottom, int height) {
        if (!roots(placed)) return "unverified root output";
        var patch = (RandomPatchFeatureConfig)placed.feature().value().config();
        if (!NetherSimplePatch.airOnly(patch)) return "unverified root filter";
        if (patch.tries() < 1 || patch.tries() > 4096) return "root work budget";
        if (patch.xzSpread() < 0 || patch.xzSpread() > 16 || patch.ySpread() < 0
                || patch.ySpread() >= ExtensionOreGeneration.SECTION_HALO) return "root patch reach";
        var modifiers = placed.placementModifiers();
        if (modifiers.size() != 2 || modifiers.get(1) != BiomePlacementModifier.of())
            return "unverified root placement";
        return BoundedNetherPlacement.uniformSourceRange(modifiers.get(0), bottom, height);
    }

    static String unsupportedLayer(PlacedFeature placed, int height) {
        var configured = placed.feature().value();
        if (configured.feature() != Feature.NETHER_FOREST_VEGETATION
                || configured.config().getClass() != NetherForestVegetationFeatureConfig.class)
            return "unverified forest feature";
        var config = (NetherForestVegetationFeatureConfig)configured.config();
        // Each offset is the difference of two bounded draws. A floor read can extend one farther.
        if (config.spreadWidth < 1 || config.spreadWidth > 17 || config.spreadHeight < 1
                || config.spreadHeight > ExtensionOreGeneration.SECTION_HALO) return "forest vegetation reach";
        if (!safe(config.stateProvider)) return "unverified forest vegetation states";
        var modifiers = placed.placementModifiers();
        if (modifiers.size() != 2 || modifiers.get(0).getClass() != CountMultilayerPlacementModifier.class
                || modifiers.get(1) != BiomePlacementModifier.of()) return "unverified forest layers";
        var count = ((Layers)modifiers.get(0)).unbound$layers();
        // At most ceil(height/2) disjoint floor transitions, then one final empty search.
        if (count.getClass() != ConstantIntProvider.class || count.getMin() < 1 || count.getMax() > 256
                || ((height + 1L) / 2 + 1) * count.getMax() * config.spreadWidth * config.spreadWidth > 65536)
            return "forest layer work budget";
        return null;
    }

    private static boolean safe(BlockStateProvider provider) {
        if (provider.getClass() == SimpleBlockStateProvider.class) return plant(provider.get(null, BlockPos.ORIGIN));
        if (provider.getClass() != WeightedBlockStateProvider.class) return false;
        var pool = ((States)provider).unbound$states();
        if (pool.getClass() != DataPool.class || pool.isEmpty()) return false;
        long total = 0;
        for (var entry : pool.getEntries()) {
            int weight = entry.getWeight().getValue();
            if (weight < 0 || !plant(entry.getData())) return false;
            total += weight;
        }
        return total > 0 && total <= Integer.MAX_VALUE;
    }

    private static boolean plant(BlockState state) {
        return state == Blocks.CRIMSON_ROOTS.getDefaultState() || state == Blocks.WARPED_ROOTS.getDefaultState()
                || state == Blocks.CRIMSON_FUNGUS.getDefaultState() || state == Blocks.WARPED_FUNGUS.getDefaultState()
                || state == Blocks.NETHER_SPROUTS.getDefaultState();
    }
}
