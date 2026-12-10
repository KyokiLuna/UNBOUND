package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.frame.PlayerFrames;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.PlayerPositionAuthority;
import dev.kyoki.unbound.gameplay.PortalTravel;
import java.util.Set;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.util.WorldSavePath;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerGameplayMixin implements PlayerPositionAuthority.Owner {
    @Unique private PlayerPositionAuthority.Binding unbound$positionBinding;

    @Override public PlayerPositionAuthority.Binding unbound$getPositionBinding() { return unbound$positionBinding; }
    @Override public void unbound$setPositionBinding(PlayerPositionAuthority.Binding binding) { unbound$positionBinding = binding; }

    @Inject(method = "teleport(Lnet/minecraft/server/world/ServerWorld;DDDFF)V", at = @At("RETURN"))
    private void unbound$absoluteWorldTeleport(ServerWorld world, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        unbound$positionBinding = null;
    }

    @Inject(method = "teleport(Lnet/minecraft/server/world/ServerWorld;DDDLjava/util/Set;FF)Z", at = @At("RETURN"))
    private void unbound$absoluteWorldTeleportWithFlags(ServerWorld world, double x, double y, double z,
                                                        Set<PositionFlag> flags, float yaw, float pitch,
                                                        CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) unbound$positionBinding = null;
    }

    @Inject(method = {"requestTeleport(DDD)V", "requestTeleportAndDismount(DDD)V", "refreshPositionAfterTeleport(DDD)V"}, at = @At("RETURN"))
    private void unbound$absoluteLocalTeleport(double x, double y, double z, CallbackInfo ci) {
        unbound$positionBinding = null;
    }

    @Inject(method = "setServerWorld", at = @At("HEAD"))
    private void unbound$endOldWorldBinding(ServerWorld world, CallbackInfo ci) {
        if (((ServerPlayerEntity)(Object)this).getServerWorld() != world) unbound$positionBinding = null;
    }

    @Inject(method = "moveToWorld", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalPortal(ServerWorld destination, CallbackInfoReturnable<Entity> ci) {
        if (PortalTravel.intercept((ServerPlayerEntity)(Object)this, destination)) ci.setReturnValue((Entity)(Object)this);
    }
    @Inject(method = "onDeath", at = @At("TAIL"))
    private void unbound$logicalDeath(DamageSource source, CallbackInfo ci) {
        GameplayAnchors.deathRecorded((ServerPlayerEntity)(Object)this);
    }
    @Inject(method = "setSpawnPoint", at = @At("TAIL"))
    private void unbound$logicalHome(RegistryKey<World> dimension, BlockPos pos, float angle, boolean forced, boolean message, CallbackInfo ci) {
        GameplayAnchors.spawnChanged((ServerPlayerEntity)(Object)this, dimension, pos, angle, forced);
    }
    @Inject(method = "writeCustomDataToNbt", at = @At("TAIL"))
    private void unbound$writeAnchors(NbtCompound nbt, CallbackInfo ci) {
        ServerPlayerEntity player = (ServerPlayerEntity)(Object)this;
        GameplayAnchors.writePlayer(player, nbt);
        var worldRoot = player.getServer().getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
        PlayerFrames.stamp(nbt, PlayerFrames.liveFrames(worldRoot), worldRoot);
    }
    @Inject(method = "readCustomDataFromNbt", at = @At("TAIL"))
    private void unbound$readAnchors(NbtCompound nbt, CallbackInfo ci) { GameplayAnchors.readPlayer((ServerPlayerEntity)(Object)this, nbt); }
}
