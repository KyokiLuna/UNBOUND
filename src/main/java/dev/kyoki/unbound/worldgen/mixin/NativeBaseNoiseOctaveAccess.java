package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeBaseNoiseHost;
import net.minecraft.util.math.noise.OctavePerlinNoiseSampler;
import net.minecraft.util.math.noise.PerlinNoiseSampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(OctavePerlinNoiseSampler.class)
abstract class NativeBaseNoiseOctaveAccess implements NativeBaseNoiseHost.OctaveAccess {
    @Shadow @Final private PerlinNoiseSampler[] octaveSamplers;

    @Override public int unbound$baseOctaveCount() { return octaveSamplers.length; }
}
