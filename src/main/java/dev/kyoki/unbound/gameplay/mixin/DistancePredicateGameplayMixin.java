package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalTravelCriteria;
import net.minecraft.predicate.NumberRange;
import net.minecraft.predicate.entity.DistancePredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DistancePredicate.class)
public interface DistancePredicateGameplayMixin extends LogicalTravelCriteria.DistanceAccess {
    @Override @Accessor("x") NumberRange.FloatRange unbound$x();
    @Override @Accessor("y") NumberRange.FloatRange unbound$y();
    @Override @Accessor("z") NumberRange.FloatRange unbound$z();
    @Override @Accessor("horizontal") NumberRange.FloatRange unbound$horizontal();
    @Override @Accessor("absolute") NumberRange.FloatRange unbound$absolute();
}
