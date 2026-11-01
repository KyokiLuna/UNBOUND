package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.client.LogicalMusicDimensions;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep native screen, dragon, underwater, creative and biome music precedence. */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMusicGameplayMixin {
    @Redirect(method = "getMusicType", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;getRegistryKey()Lnet/minecraft/registry/RegistryKey;"),
            require = 2, expect = 2)
    private RegistryKey<World> unbound$musicDimension(World world) {
        return LogicalMusicDimensions.nativeView(world.getRegistryKey());
    }
}
