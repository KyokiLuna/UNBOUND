package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.FrameEvents;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Register the native player without generating terrain around a stale login pose. */
@Mixin(ThreadedAnvilChunkStorage.class)
abstract class JoiningPlayerTicketsMixin {
    @Shadow @Final ServerWorld world;

    @Inject(method = "doesNotGenerateChunks", at = @At("HEAD"), cancellable = true)
    private void unbound$holdLoginTickets(ServerPlayerEntity player, CallbackInfoReturnable<Boolean> result) {
        if (FrameEvents.awaitingPlacement(player, world)) result.setReturnValue(true);
    }
}
