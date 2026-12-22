package dev.kyoki.unbound.gameplay.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.gameplay.LogicalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import net.minecraft.advancement.criterion.TickCriterion;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native parking legs are physical mechanics; one successful logical journey publishes criteria. */
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerTravelGameplayMixin {
    @Unique private LogicalTravel.Journey unbound$nativeJourney;
    @Unique private GameplayPosition unbound$moveSource;
    @Shadow private Vec3d enteredNetherPos;
    // Keep the surrounding inventory, health and scoreboard synchronization running.
    @WrapOperation(method = "playerTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/player/PlayerEntity;tick()V"), require = 1, allow = 1)
    private void unbound$tickOnReadyFloor(ServerPlayerEntity player, Operation<Void> original) {
        if (!TeleportService.awaitingParkingTerrain(player)) original.call(player);
    }

    // LOCATION runs outside the body tick and can itself synchronously request BIOMES.
    @WrapOperation(method = "playerTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/advancement/criterion/TickCriterion;trigger(Lnet/minecraft/server/network/ServerPlayerEntity;)V"),
            require = 1, allow = 1)
    private void unbound$sampleReadyLocation(TickCriterion criterion, ServerPlayerEntity player, Operation<Void> original) {
        if (!TeleportService.awaitingParkingTerrain(player)) original.call(criterion, player);
    }

    @Inject(method = "worldChanged", at = @At("HEAD"), cancellable = true)
    private void unbound$semanticWorldChange(ServerWorld origin, CallbackInfo ci) {
        if (LogicalTravel.suppressNative((ServerPlayerEntity)(Object)this, origin)) { enteredNetherPos = null; ci.cancel(); }
    }
    @Inject(method = "teleport(Lnet/minecraft/server/world/ServerWorld;DDDFF)V", at = @At("HEAD"))
    private void unbound$captureNativeTravel(ServerWorld destination, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        unbound$nativeJourney = LogicalTravel.nativeBeginning((ServerPlayerEntity)(Object)this, destination, x, y, z);
    }
    @Inject(method = "teleport(Lnet/minecraft/server/world/ServerWorld;DDDFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerPlayerEntity;setServerWorld(Lnet/minecraft/server/world/ServerWorld;)V"))
    private void unbound$restoreFlight(ServerWorld destination, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        LogicalTravel.syncFlight((ServerPlayerEntity)(Object)this, destination);
    }
    @Inject(method = "teleport(Lnet/minecraft/server/world/ServerWorld;DDDFF)V", at = @At("RETURN"))
    private void unbound$completeNativeTravel(ServerWorld destination, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        var journey = unbound$nativeJourney; unbound$nativeJourney = null;
        LogicalTravel.nativeCompleted((ServerPlayerEntity)(Object)this, journey);
    }
    @Inject(method = "moveToWorld", at = @At("HEAD"))
    private void unbound$captureNativeMove(ServerWorld destination, CallbackInfoReturnable<Entity> cir) {
        unbound$moveSource = LogicalTravel.nativeMoveBeginning((ServerPlayerEntity)(Object)this, destination);
    }
    @Inject(method = "moveToWorld", at = @At("RETURN"))
    private void unbound$completeNativeMove(ServerWorld destination, CallbackInfoReturnable<Entity> cir) {
        var source = unbound$moveSource; unbound$moveSource = null;
        LogicalTravel.nativeMoveCompleted((ServerPlayerEntity)(Object)this, destination, source);
    }
}
