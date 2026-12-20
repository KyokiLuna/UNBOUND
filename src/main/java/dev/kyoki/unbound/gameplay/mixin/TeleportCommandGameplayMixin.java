package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.VerticalCommandTravel;
import java.util.Collection;
import net.minecraft.command.argument.PosArgument;
import net.minecraft.entity.Entity;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.command.TeleportCommand;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TeleportCommand.class)
abstract class TeleportCommandGameplayMixin {
    @Inject(method = "execute(Lnet/minecraft/server/command/ServerCommandSource;Ljava/util/Collection;"
            + "Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/command/argument/PosArgument;"
            + "Lnet/minecraft/command/argument/PosArgument;Lnet/minecraft/server/command/TeleportCommand$LookTarget;)I",
            at = @At("HEAD"), cancellable = true)
    private static void unbound$verticalCommand(ServerCommandSource source, Collection<? extends Entity> targets,
            ServerWorld world, PosArgument position, PosArgument rotation, @Coerce Object lookTarget,
            CallbackInfoReturnable<Integer> result) {
        VerticalCommandTravel.dispatch(source, targets, world, position, rotation, lookTarget != null)
                .ifPresent(result::setReturnValue);
    }
}
