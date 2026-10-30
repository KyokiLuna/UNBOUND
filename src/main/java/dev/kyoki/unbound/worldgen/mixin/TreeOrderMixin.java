package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationPositionOrder;
import java.util.HashSet;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.feature.TreeFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Native distance buckets and equal-height decorator inputs must not inherit physical BlockPos hash order. */
@Mixin(TreeFeature.class)
public abstract class TreeOrderMixin {
    @Redirect(method = "generate(Lnet/minecraft/world/gen/feature/util/FeatureContext;)Z",
            at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Sets;newHashSet()Ljava/util/HashSet;"))
    private HashSet<BlockPos> unbound$orderedPositions() { return GenerationPositionOrder.positions(); }

    @Redirect(method = "placeLogsAndLeaves",
            at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Sets;newHashSet()Ljava/util/HashSet;"))
    private static HashSet<BlockPos> unbound$orderedDistanceBucket() { return GenerationPositionOrder.positions(); }
}
