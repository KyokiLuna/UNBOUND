package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalDimensionPredicates;
import net.minecraft.predicate.entity.LocationPredicate;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** All native block/biome/structure/light checks continue against the real world. */
@Mixin(LocationPredicate.class)
public abstract class LocationDimensionPredicateGameplayMixin {
    @Shadow @Final private RegistryKey<World> dimension;
    @Redirect(method = "test", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;getRegistryKey()Lnet/minecraft/registry/RegistryKey;"))
    private RegistryKey<World> unbound$logicalDimension(ServerWorld world) {
        return LogicalDimensionPredicates.nativeView(dimension, world.getRegistryKey());
    }
}
