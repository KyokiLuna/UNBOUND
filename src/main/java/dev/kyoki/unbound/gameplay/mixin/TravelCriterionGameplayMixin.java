package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalTravelCriteria;
import java.util.function.Predicate;
import net.minecraft.advancement.criterion.AbstractCriterion;
import net.minecraft.advancement.criterion.TravelCriterion;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;

/** Reuse native tracked conditions, player predicates and grants, changing only the spatial predicate. */
@Mixin(TravelCriterion.class)
public abstract class TravelCriterionGameplayMixin extends AbstractCriterion<TravelCriterion.Conditions>
        implements LogicalTravelCriteria.CriterionAccess {
    @Override public void unbound$triggerExact(ServerPlayerEntity player, Predicate<TravelCriterion.Conditions> predicate) {
        trigger(player, predicate);
    }
}
