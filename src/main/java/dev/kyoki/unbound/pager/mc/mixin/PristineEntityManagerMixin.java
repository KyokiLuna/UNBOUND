package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.world.entity.EntityLike;
import net.minecraft.world.entity.SectionedEntityCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerEntityManager.class)
public abstract class PristineEntityManagerMixin<T extends EntityLike> implements PristineTerrainChunk.EntityState, dev.kyoki.unbound.gameplay.EntityTransit.Storage<T> {
    @Shadow @Final private SectionedEntityCache<T> cache;
    @Shadow @Final private net.minecraft.world.storage.ChunkDataAccess<T> dataAccess;
    @Override public net.minecraft.world.storage.ChunkDataAccess<T> unbound$transitStorage() { return dataAccess; }
    @Override public java.util.List<T> unbound$transitEntities() {
        var entities = new java.util.ArrayList<T>();
        for (long pos : cache.getChunkPositions()) cache.getTrackingSections(pos).forEach(section -> section.stream().forEach(entities::add));
        return java.util.List.copyOf(entities);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "addEntity(Lnet/minecraft/world/entity/EntityLike;Z)Z", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void unbound$suppressJournalCopies(T entity, boolean existing,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (entity instanceof net.minecraft.entity.Entity nativeEntity && dev.kyoki.unbound.gameplay.EntityTransit.suppress(nativeEntity))
            callback.setReturnValue(false);
    }
    @Shadow public abstract boolean isLoaded(long chunkPos);

    @Override public boolean unbound$loadedEntitiesEmpty(long chunkPos) {
        return isLoaded(chunkPos) && cache.getTrackingSections(chunkPos).allMatch(section -> section.isEmpty());
    }
}
