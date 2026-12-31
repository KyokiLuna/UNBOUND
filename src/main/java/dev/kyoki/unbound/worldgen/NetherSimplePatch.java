package dev.kyoki.unbound.worldgen;

import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.gen.blockpredicate.BlockPredicate;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomPatchFeatureConfig;
import net.minecraft.world.gen.feature.SimpleBlockFeatureConfig;
import net.minecraft.world.gen.placementmodifier.BlockFilterPlacementModifier;
import net.minecraft.world.gen.stateprovider.SimpleBlockStateProvider;

/** Certify the native air + substrate filter without invoking arbitrary placement callbacks. */
public final class NetherSimplePatch {
    private NetherSimplePatch() { }

    public interface Filter { BlockPredicate unbound$predicate(); }
    public interface Combined { List<BlockPredicate> unbound$predicates(); }
    public interface Offset { Vec3i unbound$offset(); }
    public interface BlocksList { RegistryEntryList<Block> unbound$blocks(); }

    private static final Class<?> ALL = BlockPredicate.allOf(List.of()).getClass();
    private static final Class<?> MATCH = BlockPredicate.IS_AIR.getClass();

    private static BlockState output(PlacedFeature placed) {
        var root = placed.feature().value();
        if (root.feature() != Feature.RANDOM_PATCH || !(root.config() instanceof RandomPatchFeatureConfig patch)) return null;
        var child = patch.feature().value().feature().value();
        if (child.feature() != Feature.SIMPLE_BLOCK || !(child.config() instanceof SimpleBlockFeatureConfig simple)
                || simple.toPlace().getClass() != SimpleBlockStateProvider.class) return null;
        // The exact vanilla constant provider reads neither the random nor the position.
        return simple.toPlace().get(null, BlockPos.ORIGIN);
    }

    static boolean mushroom(PlacedFeature placed) {
        var state = output(placed);
        return state == Blocks.BROWN_MUSHROOM.getDefaultState() || state == Blocks.RED_MUSHROOM.getDefaultState();
    }

    static Block ground(PlacedFeature placed) {
        var state = output(placed);
        if (state == Blocks.FIRE.getDefaultState()) return Blocks.NETHERRACK;
        if (state == Blocks.SOUL_FIRE.getDefaultState()) return Blocks.SOUL_SOIL;
        return null;
    }

    static String unsupported(RandomPatchFeatureConfig patch, Block ground, int count, long min, long max, int height) {
        if (patch.tries() < 1 || patch.tries() > 4096 || (long)count * patch.tries() > 4096)
            return "fire patch work budget";
        // Include the floor read. Every child must stay in the evaluated band and 3x3 neighborhood.
        if (patch.xzSpread() < 0 || patch.xzSpread() > 16 || patch.ySpread() < 0
                || min - patch.ySpread() < 1 || max + patch.ySpread() >= height) return "fire patch reach";
        var modifiers = patch.feature().value().placementModifiers();
        if (modifiers.size() != 1 || modifiers.get(0).getClass() != BlockFilterPlacementModifier.class)
            return "unverified fire placement";
        var predicate = ((Filter)modifiers.get(0)).unbound$predicate();
        if (predicate.getClass() != ALL) return "unverified fire predicate";
        var terms = ((Combined)predicate).unbound$predicates();
        if (terms.size() != 2 || !matches(terms.get(0), Vec3i.ZERO, Blocks.AIR)
                || !matches(terms.get(1), Direction.DOWN.getVector(), ground)) return "unverified fire ground";
        return null;
    }

    static boolean airOnly(RandomPatchFeatureConfig patch) {
        var child = patch.feature().value();
        return PrivatePatchRegion.filtered(child)
                && matches(((Filter)child.placementModifiers().get(0)).unbound$predicate(), Vec3i.ZERO, Blocks.AIR);
    }

    private static boolean matches(BlockPredicate predicate, Vec3i offset, Block block) {
        if (predicate.getClass() != MATCH || !offset.equals(((Offset)predicate).unbound$offset())) return false;
        var blocks = ((BlocksList)predicate).unbound$blocks();
        return blocks.getTagKey().isEmpty() && blocks.size() == 1 && blocks.get(0).value() == block;
    }
}
