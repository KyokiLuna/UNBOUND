package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalWorldSpawn;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native consumers receive the same bounded spawn view used by the current world's spawn packet. */
@Mixin(World.class)
public abstract class WorldSpawnGameplayMixin {
    @Inject(method = "getSpawnPos", at = @At("HEAD"), cancellable = true)
    private void unbound$spawnView(CallbackInfoReturnable<BlockPos> cir) {
        if (LogicalWorldSpawn.handles((World)(Object)this))
            cir.setReturnValue(LogicalWorldSpawn.view((ServerWorld)(Object)this).position());
    }
    @Inject(method = "getSpawnAngle", at = @At("HEAD"), cancellable = true)
    private void unbound$spawnAngle(CallbackInfoReturnable<Float> cir) {
        if (LogicalWorldSpawn.handles((World)(Object)this))
            cir.setReturnValue(LogicalWorldSpawn.view((ServerWorld)(Object)this).angle());
    }
}
