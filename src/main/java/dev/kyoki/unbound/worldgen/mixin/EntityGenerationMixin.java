package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.EntityGeneration;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.TeleportTarget;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reset constructor RNG before subclasses consume it, only inside the two explicit worldgen scopes. */
@Mixin(Entity.class)
public abstract class EntityGenerationMixin {
    @Shadow @Final protected Random random;

    @Inject(method = "readNbt", at = @At("HEAD"))
    private void unbound$translatePlayerBeforePosition(NbtCompound nbt, CallbackInfo callback) {
        if ((Object)this instanceof ServerPlayerEntity player && player.getServer() != null) {
            var worldRoot = player.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT).toAbsolutePath().normalize();
            dev.kyoki.unbound.frame.PlayerFrames.translate(nbt,dev.kyoki.unbound.frame.PlayerFrames.liveFrames(worldRoot),worldRoot);
        }
    }

    @Inject(method = "moveToWorld", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalPortal(ServerWorld destination, CallbackInfoReturnable<Entity> callback) {
        if (dev.kyoki.unbound.gameplay.PortalTravel.intercept((Entity)(Object)this,destination)) callback.setReturnValue(null);
    }

    @Inject(method = "getTeleportTarget", at = @At("HEAD"), cancellable = true)
    private void unbound$preparedPortalTarget(ServerWorld destination, CallbackInfoReturnable<TeleportTarget> callback) {
        TeleportTarget target = dev.kyoki.unbound.gameplay.PortalTravel.nativeTarget((Entity)(Object)this);
        if (target != null) callback.setReturnValue(target);
    }

    @Inject(method = "attemptTickInVoid", at = @At("HEAD"), cancellable = true)
    private void unbound$noVoidFloor(CallbackInfo callback) {
        if (dev.kyoki.unbound.safety.SafetyEvents.unboundedVoid((Entity)(Object)this)) callback.cancel();
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void unbound$deterministicConstruction(EntityType<?> type, World world, CallbackInfo callback) {
        EntityGeneration.initialize((Entity)(Object)this, random);
    }
}
