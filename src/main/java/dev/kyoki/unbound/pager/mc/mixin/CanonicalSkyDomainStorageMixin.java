package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.InitializedDarkSky;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.SkyLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native implicit upper SKY and newly allocated sparse rows obey the same initialized dark domain. */
@Mixin(SkyLightStorage.class)
public abstract class CanonicalSkyDomainStorageMixin implements CanonicalSkyDomain.Tracked {
    @Unique private volatile CanonicalSkyDomain.Domain unbound$domain;
    @Override public CanonicalSkyDomain.Domain unbound$skyDomain() { return unbound$domain; }
    @Override public void unbound$skyDomain(CanonicalSkyDomain.Domain domain) { unbound$domain = domain; }
    @Inject(method = "getLight(JZ)I", at = @At("HEAD"), cancellable = true)
    private void unbound$darkFallback(long position, boolean cached, CallbackInfoReturnable<Integer> ci) {
        if (!CanonicalSkyDomain.allowsBlock(this, position)) ci.setReturnValue(0);
    }
    @Inject(method = "createSection", at = @At("HEAD"), cancellable = true)
    private void unbound$darkSparseSection(long section, CallbackInfoReturnable<ChunkNibbleArray> ci) {
        if (!CanonicalSkyDomain.allowsSection(this, section)) ci.setReturnValue(new InitializedDarkSky());
    }
}
