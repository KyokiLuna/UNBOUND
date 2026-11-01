package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalSpawnProtection;
import dev.kyoki.unbound.gameplay.LogicalWorldSpawn;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.dedicated.MinecraftDedicatedServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftDedicatedServer.class)
public abstract class DedicatedServerSpawnGameplayMixin {
    @Inject(method = "isSpawnProtected", at = @At("HEAD"), cancellable = true)
    private void unbound$logicalSpawnProtection(ServerWorld world, BlockPos pos, PlayerEntity player,
            CallbackInfoReturnable<Boolean> cir) {
        if (LogicalWorldSpawn.handles(world))
            cir.setReturnValue(LogicalSpawnProtection.isProtected((MinecraftDedicatedServer)(Object)this, world, pos, player));
    }
}
