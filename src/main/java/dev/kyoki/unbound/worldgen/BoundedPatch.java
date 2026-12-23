package dev.kyoki.unbound.worldgen;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.structure.rule.BlockStateMatchRuleTest;
import net.minecraft.world.gen.feature.EmeraldOreFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomPatchFeatureConfig;
import net.minecraft.world.gen.placementmodifier.BiomePlacementModifier;
import net.minecraft.world.gen.placementmodifier.SquarePlacementModifier;

/** Proof obligations for the stock random patch -> replace single block chain.
 * The native implementations do the actual sampling and writes in the private owner region. */
final class BoundedPatch {
    private BoundedPatch() { }

    /** Null means every possible placement is local, host-dependent and free of live side effects. */
    static String unsupported(PlacedFeature placed) {
        var root = placed.feature().value();
        if (root.feature() != Feature.RANDOM_PATCH || !(root.config() instanceof RandomPatchFeatureConfig patch))
            return "unverified feature implementation";
        // A single in-square maps the origin to [0,15]. The triangular offsets then
        // stay in [-16,31]. Keeping Y fixed avoids crossing the native stratum.
        boolean square = false;
        for (var modifier : placed.placementModifiers()) {
            if (modifier == BiomePlacementModifier.of()) continue;
            if (modifier != SquarePlacementModifier.of() || square) return "unverified outer placement";
            square = true;
        }
        if (patch.xzSpread() < 0 || patch.xzSpread() > 16 || patch.ySpread() != 0) return "patch reach";
        if (patch.tries() < 1 || patch.tries() > 4096) return "patch work budget";
        var child = patch.feature().value();
        if (!child.placementModifiers().isEmpty()) return "nested placement";
        var configured = child.feature().value();
        if (configured.feature() != Feature.REPLACE_SINGLE_BLOCK
                || !(configured.config() instanceof EmeraldOreFeatureConfig replacement))
            return "nested feature implementation";
        for (var target : replacement.targets) {
            var rule = target.target;
            if (rule.getClass() != BlockMatchRuleTest.class && rule.getClass() != BlockStateMatchRuleTest.class)
                return "unverified host predicate";
            // Both exact vanilla matchers are pure and never consult the random stream.
            if (rule.test(Blocks.AIR.getDefaultState(), null)) return "air requires an empty-column pass";
            if (target.state.getBlock().getClass() != Block.class || target.state.isAir()
                    || target.state.hasBlockEntity() || !target.state.getFluidState().isEmpty()
                    || target.state.hasRandomTicks()) return "replacement requires live block behavior";
        }
        return null;
    }
}
