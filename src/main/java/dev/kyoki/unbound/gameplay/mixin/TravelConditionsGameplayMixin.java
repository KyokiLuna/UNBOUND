package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalTravelCriteria;
import net.minecraft.advancement.criterion.TravelCriterion;
import net.minecraft.predicate.entity.DistancePredicate;
import net.minecraft.predicate.entity.LocationPredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TravelCriterion.Conditions.class)
public interface TravelConditionsGameplayMixin extends LogicalTravelCriteria.ConditionsAccess {
    @Override @Accessor("startPos") LocationPredicate unbound$start();
    @Override @Accessor("distance") DistancePredicate unbound$distance();
}
