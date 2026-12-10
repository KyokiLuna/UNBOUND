package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeBaseNoiseHost;
import net.minecraft.util.math.noise.PerlinNoiseSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PerlinNoiseSampler.class)
public interface NativeBaseNoisePerlinAccess extends NativeBaseNoiseHost.PerlinAccess {
    @Override @Accessor("permutation") byte[] unbound$basePermutation();
}
