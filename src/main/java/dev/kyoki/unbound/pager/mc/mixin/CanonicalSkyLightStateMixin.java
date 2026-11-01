package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import dev.kyoki.unbound.pager.mc.CanonicalSavedLight;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Chunk.class)
public abstract class CanonicalSkyLightStateMixin implements CanonicalSkyLight.Tracked {
    @Unique private volatile CanonicalSkyLight.Proof unbound$skyLight;
    @Unique private volatile Object unbound$geometryToken = new Object();
    @Unique private volatile CanonicalSavedLight.Lease unbound$savedLight;
    @Override public CanonicalSkyLight.Proof unbound$skyLight() { return unbound$skyLight; }
    @Override public void unbound$skyLight(CanonicalSkyLight.Proof proof) { unbound$skyLight = proof; }
    @Override public Object unbound$geometryToken() { return unbound$geometryToken; }
    @Override public void unbound$geometryToken(Object token) { unbound$geometryToken = token; }
    @Override public CanonicalSavedLight.Lease unbound$savedLight() { return unbound$savedLight; }
    @Override public void unbound$savedLight(CanonicalSavedLight.Lease lease) { unbound$savedLight = lease; }
}
