package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalEndFight;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.entity.boss.dragon.EnderDragonSpawnState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderDragonFight.class)
abstract class EndArenaGameplayMixin {
    @Shadow @Final private ServerWorld world;
    @Shadow @Final private BlockPos origin;
    @Shadow private boolean doLegacyCheck;
    @Shadow private boolean skipChunksLoadedCheck;
    @Shadow private EnderDragonSpawnState dragonSpawnState;

    @Inject(method = "areChunksLoaded", at = @At("HEAD"), cancellable = true, require = 1, expect = 1)
    private void unbound$waitForArena(CallbackInfoReturnable<Boolean> result) {
        // An active respawn has its own native recovery and crystal sequencing.
        if (!skipChunksLoadedCheck && dragonSpawnState == null && origin.equals(BlockPos.ORIGIN)
                && LogicalEndFight.waiting(world, (EnderDragonFight)(Object)this, doLegacyCheck))
            result.setReturnValue(false);
    }
}
