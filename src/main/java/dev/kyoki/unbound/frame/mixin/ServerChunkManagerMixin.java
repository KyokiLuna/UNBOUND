package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import net.minecraft.server.world.ServerChunkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The chunk manager's four-entry "recently used chunk" cache is keyed by physical position. */
@Mixin(ServerChunkManager.class)
public abstract class ServerChunkManagerMixin implements PhysicalCache {
    @Shadow protected abstract void initChunkCaches();

    @Override public void unbound$purgePhysicalCache() { this.initChunkCaches(); }
}
