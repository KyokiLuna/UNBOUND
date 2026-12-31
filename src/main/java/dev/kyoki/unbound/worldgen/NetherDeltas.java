package dev.kyoki.unbound.worldgen;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.intprovider.ConstantIntProvider;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.util.math.intprovider.UniformIntProvider;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.feature.BasaltColumnsFeatureConfig;
import net.minecraft.world.gen.feature.DeltaFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.ReplaceBlobsFeatureConfig;
import net.minecraft.world.gen.placementmodifier.BiomePlacementModifier;
import net.minecraft.world.gen.placementmodifier.CountMultilayerPlacementModifier;
import net.minecraft.world.gen.placementmodifier.CountPlacementModifier;
import net.minecraft.world.gen.placementmodifier.SquarePlacementModifier;

/** Native Basalt Deltas implementations run within one source band and its write halo. */
final class NetherDeltas {
    private NetherDeltas() { }

    static boolean handles(Feature<?> feature) {
        return feature == Feature.DELTA_FEATURE || feature == Feature.BASALT_COLUMNS
                || feature == Feature.NETHERRACK_REPLACE_BLOBS;
    }

    private static boolean bounded(IntProvider value, int min, int max) {
        return (value.getClass() == ConstantIntProvider.class || value.getClass() == UniformIntProvider.class)
                && value.getMin() >= min && value.getMin() <= value.getMax() && value.getMax() <= max;
    }

    static String unsupported(PlacedFeature placed, int bottom, int height) {
        var root = placed.feature().value();
        var modifiers = placed.placementModifiers();
        if (height <= 0 || !handles(root.feature())) return "unverified delta feature";
        if (root.feature() == Feature.NETHERRACK_REPLACE_BLOBS) {
            if (root.config().getClass() != ReplaceBlobsFeatureConfig.class) return "unverified blob config";
            var config = (ReplaceBlobsFeatureConfig)root.config();
            if (config.target != Blocks.NETHERRACK.getDefaultState()
                    || config.state != Blocks.BASALT.getDefaultState() && config.state != Blocks.BLACKSTONE.getDefaultState())
                return "unverified blob states";
            if (modifiers.size() != 4 || modifiers.get(0).getClass() != CountPlacementModifier.class
                    || modifiers.get(1) != SquarePlacementModifier.of() || modifiers.get(3) != BiomePlacementModifier.of())
                return "unverified blob placement";
            // Search stops at source bottom + 2. The surrounding l1 ball can extend below it.
            var count = ((BoundedNetherPlacement.Count)modifiers.get(0)).unbound$countProvider();
            if (!bounded(count, 1, 256) || !bounded(config.getRadius(), 0, 12)) return "unverified blob bounds";
            long r = config.getRadius().getMax();
            long cells = (4*r*r*r + 6*r*r + 8*r + 3) / 3;
            if (count.getMax() * (cells + height) > 65536) return "blob search and write budget";
            return BoundedNetherPlacement.uniformSourceRange(modifiers.get(2), bottom, height);
        }
        if (modifiers.size() != 2 || modifiers.get(0).getClass() != CountMultilayerPlacementModifier.class
                || modifiers.get(1) != BiomePlacementModifier.of()) return "unverified delta layers";
        var count = ((NetherFlora.Layers)modifiers.get(0)).unbound$layers();
        if (!bounded(count, 1, 256)) return "unverified delta layer count";
        long attempts = ((height + 1L) / 2 + 1) * count.getMax();
        if (root.feature() == Feature.DELTA_FEATURE) {
            if (root.config().getClass() != DeltaFeatureConfig.class) return "unverified pool config";
            var pool = (DeltaFeatureConfig)root.config();
            if (pool.getContents() != Blocks.LAVA.getDefaultState() || pool.getRim() != Blocks.MAGMA_BLOCK.getDefaultState())
                return "unverified pool states";
            if (!bounded(pool.getSize(), 0, 16) || !bounded(pool.getRimSize(), 0, 16)
                    || pool.getSize().getMax() + pool.getRimSize().getMax() > 16) return "pool outside write halo";
            long r = pool.getSize().getMax();
            if (attempts > 4096 || attempts * 2 * (1 + 2*r*(r+1)) > 655360) return "pool work budget";
            return null;
        }
        if (root.config().getClass() != BasaltColumnsFeatureConfig.class) return "unverified column config";
        var column = (BasaltColumnsFeatureConfig)root.config();
        // Native center spread <= 8, horizontal reach <= 3. The support search travels
        // at most 2*reach-1 rows before building up to height+1 basalt blocks.
        if (!bounded(column.getReach(), 0, 3) || !bounded(column.getHeight(), 1, 10))
            return "column outside write halo";
        int width = 2 * column.getReach().getMax() + 1;
        if (attempts > 512 || attempts * 50 * width * width * (column.getHeight().getMax() + 1) > 4000000)
            return "column work budget";
        return null;
    }

    // ChunkRegion marks magma for post-processing. Still delta lava gets no spring tick.
    static void publish(Chunk target, int x, int y, int z, BlockState state) {
        target.getSection((y - target.getBottomY()) >> 4).setBlockState(x, y & 15, z, state, false);
        if (state.isOf(Blocks.MAGMA_BLOCK))
            target.markBlockForPostProcessing(new BlockPos(target.getPos().getStartX() + x, y, target.getPos().getStartZ() + z));
    }
}
