package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.RuntimeTemperature;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerWorld.class)
public abstract class ServerWeatherTemperatureMixin {
    @Redirect(method = "tickChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/biome/Biome;getPrecipitation(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/world/biome/Biome$Precipitation;"))
    private Biome.Precipitation unbound$precipitation(Biome biome, BlockPos pos) {
        return RuntimeTemperature.precipitation(biome, (ServerWorld)(Object)this, pos);
    }
}
