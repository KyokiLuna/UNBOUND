package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalMap;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import net.minecraft.entity.Entity;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.map.MapState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FilledMapItem.class)
public abstract class MapGameplayMixin {
    @Inject(method = "getMapState(Ljava/lang/Integer;Lnet/minecraft/world/World;)Lnet/minecraft/item/map/MapState;", at = @At("RETURN"))
    private static void unbound$projectMap(Integer id, World world, CallbackInfoReturnable<MapState> ci) {
        if (world instanceof ServerWorld server) LogicalMaps.project(server, ci.getReturnValue());
    }
    @Inject(method = "updateColors", at = @At("HEAD"), cancellable = true)
    private void unbound$localColors(World world, Entity entity, MapState state, CallbackInfo ci) {
        if (!((LogicalMap)state).unbound$active()) ci.cancel();
    }
}
