package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Chunk.class)
public abstract class CanonicalSkyLightStateMixin implements CanonicalSkyLight.Tracked {
    @Unique private volatile CanonicalSkyLight.Proof unbound$skyLight;
    @Override public CanonicalSkyLight.Proof unbound$skyLight() { return unbound$skyLight; }
    @Override public void unbound$skyLight(CanonicalSkyLight.Proof proof) { unbound$skyLight = proof; }
}
