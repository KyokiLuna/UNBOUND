package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Chunk.class)
public abstract class CanonicalSkyBoundaryStateMixin implements CanonicalSkyBoundary.Tracked {
    @Unique private volatile CanonicalSkyBoundary.Proof unbound$boundary;
    @Override public CanonicalSkyBoundary.Proof unbound$skyBoundary() { return unbound$boundary; }
    @Override public void unbound$skyBoundary(CanonicalSkyBoundary.Proof proof) { unbound$boundary = proof; }
}
