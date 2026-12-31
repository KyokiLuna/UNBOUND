package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NetherFirePatch;
import java.util.List;
import net.minecraft.world.gen.blockpredicate.BlockPredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.gen.blockpredicate.CombinedBlockPredicate")
interface CombinedPredicateAccess extends NetherFirePatch.Combined {
    @Override @Accessor("predicates") List<BlockPredicate> unbound$predicates();
}
