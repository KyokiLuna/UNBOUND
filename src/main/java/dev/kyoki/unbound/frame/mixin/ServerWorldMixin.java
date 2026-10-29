package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.village.raid.RaidManager;
import net.minecraft.world.StructureLocator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** One entry point that flushes and purges every vanilla physical-position cache a world owns. */
@Mixin(ServerWorld.class)
public abstract class ServerWorldMixin implements PhysicalCache {
    @Shadow @Final private StructureLocator structureLocator;
    @Shadow @Final protected RaidManager raidManager;
    @Shadow public abstract net.minecraft.server.world.ServerChunkManager getChunkManager();

    @Override public void unbound$flushPhysical() {
        ((PhysicalCache) (Object) this.getChunkManager().getPointOfInterestStorage()).unbound$flushPhysical();
    }

    @Override public void unbound$purgePhysicalCache() {
        ((PhysicalCache) (Object) this.structureLocator).unbound$purgePhysicalCache();
        ((PhysicalCache) (Object) this.raidManager).unbound$purgePhysicalCache();
        ((PhysicalCache) (Object) this.getChunkManager().getPointOfInterestStorage()).unbound$purgePhysicalCache();
        ((PhysicalCache) (Object) this.getChunkManager()).unbound$purgePhysicalCache();
    }
}
