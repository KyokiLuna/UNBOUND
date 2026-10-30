package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationPositionOrder;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.feature.VegetationPatchFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Covers both dry and waterlogged patch sets before the shared native probability/nested-feature RNG loop. */
@Mixin(VegetationPatchFeature.class)
public abstract class VegetationOrderMixin {
    @ModifyVariable(method = "generateVegetation", at = @At("HEAD"), argsOnly = true)
    private Set<BlockPos> unbound$orderedGround(Set<BlockPos> positions) { return GenerationPositionOrder.canonical(positions); }
}
