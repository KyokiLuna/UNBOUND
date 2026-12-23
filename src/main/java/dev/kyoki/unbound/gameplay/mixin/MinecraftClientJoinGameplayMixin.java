package dev.kyoki.unbound.gameplay.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.client.LogicalJoinScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ProgressScreen;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientJoinGameplayMixin {
    @WrapOperation(method = "joinWorld", at = @At(value = "NEW",
            target = "net/minecraft/client/gui/screen/ProgressScreen"), require = 1, expect = 1, allow = 1)
    private ProgressScreen unbound$joinProgress(boolean close, Operation<ProgressScreen> original, ClientWorld destination) {
        return LogicalJoinScreen.appliesTo(destination.getRegistryKey(), MinecraftClient.getInstance().getServer())
                ? new LogicalJoinScreen(close) : original.call(close);
    }
}
