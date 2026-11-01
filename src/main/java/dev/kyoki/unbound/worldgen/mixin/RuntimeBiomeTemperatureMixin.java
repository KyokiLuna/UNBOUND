package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.RuntimeTemperature;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Temperature is logical; native block, fluid, light and placement checks remain physical. */
@Mixin(Biome.class)
public abstract class RuntimeBiomeTemperatureMixin {
    @Redirect(method = "canSetIce(Lnet/minecraft/world/WorldView;Lnet/minecraft/util/math/BlockPos;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/Biome;doesNotSnow(Lnet/minecraft/util/math/BlockPos;)Z"))
    private boolean unbound$ice(Biome biome, BlockPos pos, WorldView world, BlockPos original, boolean waterCheck) {
        return RuntimeTemperature.doesNotSnow(biome, world, pos);
    }

    @Redirect(method = "canSetSnow", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/biome/Biome;doesNotSnow(Lnet/minecraft/util/math/BlockPos;)Z"))
    private boolean unbound$snow(Biome biome, BlockPos pos, WorldView world, BlockPos original) {
        return RuntimeTemperature.doesNotSnow(biome, world, pos);
    }
}
