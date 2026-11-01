package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalOverworldGameplay;
import net.minecraft.server.command.TimeCommand;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Native /time loops all worlds; the primary has already updated their shared clock. */
@Mixin(TimeCommand.class)
public abstract class TimeCommandOverworldGameplayMixin {
    @Redirect(method = {"executeSet", "executeAdd"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;setTimeOfDay(J)V"))
    private static void unbound$oneClock(ServerWorld world, long time) { LogicalOverworldGameplay.commandTime(world, time); }
}
