package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.PortalTravel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.world.ServerWorld;
import dev.kyoki.unbound.frame.PlayerFrames;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.util.WorldSavePath;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerGameplayMixin {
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
