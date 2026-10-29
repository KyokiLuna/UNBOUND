package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.world.entity.EntityLike;
import net.minecraft.world.entity.SectionedEntityCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerEntityManager.class)
public abstract class PristineEntityManagerMixin<T extends EntityLike> implements PristineTerrainChunk.EntityState {
    @Shadow @Final private SectionedEntityCache<T> cache;
    @Shadow public abstract boolean isLoaded(long chunkPos);

    @Override public boolean unbound$loadedEntitiesEmpty(long chunkPos) {
        return isLoaded(chunkPos) && cache.getTrackingSections(chunkPos).allMatch(section -> section.isEmpty());
    }
}
