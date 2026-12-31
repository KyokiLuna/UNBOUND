package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.collection.DataPool;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.HugeFungusFeatureConfig;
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

    /** Other owners can replace the substrate after native placement.
     * Resolve changed floors in publication order before emitting plants or fire, including row bottom-1.
     * The frozen contributions share the same original terrain, so the first change wins. */
    static final class Support {
        private final int bottom, top;
        private final Int2ObjectOpenHashMap<BlockState> floors = new Int2ObjectOpenHashMap<>();

        Support(int bottom, int top) {
            this.bottom = bottom;
            this.top = top;
        }

        private static boolean dependent(BlockState state) {
            return state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE) || plant(state);
        }

        private static int key(int x, int y, int z) { return (y << 8) | (z << 4) | x; }

        // Index only the dependent cells, never a copy of all ore, basalt and lava changes.
        void watch(OreContribution writes, int column, int band) {
            for (int i = writes.start(column); i < writes.end(column); i++) {
                int y = band + writes.y(i);
                if (y >= bottom && y < top && dependent(writes.state(i)))
                    floors.put(key(writes.x(i), y, writes.z(i)), null);
            }
        }

        void collect(OreContribution writes, int column, int band) {
            if (floors.isEmpty()) return;
            for (int i = writes.start(column); i < writes.end(column); i++) {
                int y = band + writes.y(i) + 1;
                if (y >= bottom && y < top)
                    floors.replace(key(writes.x(i), y, writes.z(i)), null, writes.state(i));
            }
        }

        boolean allows(int x, int y, int z, BlockState output) {
            if (floors.isEmpty() || !dependent(output)) return true;
            var floor = floors.get(key(x, y, z));
            if (floor == null) return true;
            if (output.isOf(Blocks.FIRE)) return floor.isOf(Blocks.NETHERRACK);
            if (output.isOf(Blocks.SOUL_FIRE)) return floor.isOf(Blocks.SOUL_SOIL);
            return floor.isOf(Blocks.SOUL_SOIL) || floor.isIn(net.minecraft.registry.tag.BlockTags.NYLIUM)
                    || floor.isIn(net.minecraft.registry.tag.BlockTags.DIRT) || floor.isOf(Blocks.FARMLAND)
                    || floor.isOf(Blocks.MYCELIUM) && (output.isOf(Blocks.CRIMSON_FUNGUS) || output.isOf(Blocks.WARPED_FUNGUS));
        }
    }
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

    static String unsupportedFungus(PlacedFeature placed, int bottom, int height) {
        var feature = placed.feature().value();
        if (feature.feature() != Feature.HUGE_FUNGUS || feature.config().getClass() != HugeFungusFeatureConfig.class)
            return "unverified huge fungus";
        var config = (HugeFungusFeatureConfig)feature.config();
        // HugeFungusFeature compares local Y against getWorldHeight(), not top Y.
        // With a zero-based source, the tallest cap stays inside the band. The lowest
        // hanging vine reaches 11 below the origin, within the normal 16-row halo.
        if (bottom != 0 || height <= 0 || config.planted) return "unverified fungus height or planted mode";
        boolean crimson = config.validBaseBlock == Blocks.CRIMSON_NYLIUM.getDefaultState();
        if (!crimson && config.validBaseBlock != Blocks.WARPED_NYLIUM.getDefaultState()
                || config.stemState != (crimson ? Blocks.CRIMSON_STEM : Blocks.WARPED_STEM).getDefaultState()
                || config.hatState != (crimson ? Blocks.NETHER_WART_BLOCK : Blocks.WARPED_WART_BLOCK).getDefaultState()
                || config.decorationState != Blocks.SHROOMLIGHT.getDefaultState()) return "unverified fungus states";
        var predicate = config.replaceableBlocks;
        if (predicate.getClass() != net.minecraft.world.gen.blockpredicate.BlockPredicate.IS_AIR.getClass()
                || !net.minecraft.util.math.Vec3i.ZERO.equals(((NetherSimplePatch.Offset)predicate).unbound$offset()))
            return "unverified fungus replacement predicate";
        var blocks = ((NetherSimplePatch.BlocksList)predicate).unbound$blocks();
        if (blocks.getTagKey().isPresent() || blocks.size() > 128) return "unverified fungus replacement list";
        var modifiers = placed.placementModifiers();
        if (modifiers.size() != 2 || modifiers.get(0).getClass() != CountMultilayerPlacementModifier.class
                || modifiers.get(1) != BiomePlacementModifier.of()) return "unverified fungus layers";
        var count = ((Layers)modifiers.get(0)).unbound$layers();
        // Bound the number of native attempts including the final unsuccessful layer.
        // One attempt visits at most 9 stem columns, 14 cap layers of radius four,
        // and a vine of length at most 11 under each crimson cap cell.
        if (count.getClass() != ConstantIntProvider.class || count.getMin() < 1
                || ((height + 1L) / 2 + 1) * count.getMax() > 1024) return "fungus layer work budget";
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
