package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NetherSimplePatch;
import net.minecraft.world.gen.blockpredicate.BlockPredicate;
import net.minecraft.world.gen.placementmodifier.BlockFilterPlacementModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockFilterPlacementModifier.class)
interface PatchFilterAccess extends NetherSimplePatch.Filter {
    @Override @Accessor("predicate") BlockPredicate unbound$predicate();
}
