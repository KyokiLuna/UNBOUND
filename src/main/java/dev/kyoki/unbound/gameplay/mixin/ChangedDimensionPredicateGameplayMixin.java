package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalDimensionPredicates;
import net.minecraft.advancement.criterion.ChangedDimensionCriterion;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Match the native criterion without altering saved dimension predicates or custom keys. */
@Mixin(ChangedDimensionCriterion.Conditions.class)
public abstract class ChangedDimensionPredicateGameplayMixin {
    @Shadow @Final private RegistryKey<World> from;
    @Shadow @Final private RegistryKey<World> to;
    @Inject(method = "matches", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalDimensions(RegistryKey<World> from, RegistryKey<World> to, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(LogicalDimensionPredicates.matches(this.from, from) && LogicalDimensionPredicates.matches(this.to, to));
    }
}
