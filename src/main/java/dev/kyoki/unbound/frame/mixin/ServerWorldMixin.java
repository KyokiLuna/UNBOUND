package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.item.map.MapState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.raid.RaidManager;
import net.minecraft.world.StructureLocator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One entry point that flushes and purges every vanilla physical-position cache a world owns. */
@Mixin(ServerWorld.class)
public abstract class ServerWorldMixin implements PhysicalCache, ServerEntityAccess {
    @Shadow @Final private ServerEntityManager<Entity> entityManager;
    @Override public ServerEntityManager<Entity> unbound$entityManager() { return entityManager; }
    @Shadow @Final private StructureLocator structureLocator;
    @Shadow @Final protected RaidManager raidManager;
    @Shadow public abstract net.minecraft.server.world.ServerChunkManager getChunkManager();

    @Inject(method = "setSpawnPos", at = @At("HEAD"), cancellable = true)
    private void unbound$spawnIdentity(BlockPos pos, float angle, CallbackInfo ci) {
        ServerWorld world = (ServerWorld)(Object)this;
        if (RebaseEngine.isUnbound(world.getRegistryKey()) && RebaseEngine.of(world.getServer()).frameOf(world) != null) {
            GameplayAnchors.worldSpawnChanged(world, pos, angle);
            ci.cancel();
        }
    }

    @Inject(method = "putMapState", at = @At("HEAD"))
    private void unbound$mapIdentity(String id, MapState state, CallbackInfo ci) {
        LogicalMaps.created((ServerWorld)(Object)this, state);
    }
    @Inject(method="getMapState",at=@At("RETURN"))
    private void unbound$loadedMapIdentity(String id,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<MapState> ci){
        LogicalMaps.loaded((ServerWorld)(Object)this,ci.getReturnValue());
    }

    @Override public void unbound$flushPhysical() {
        ((PhysicalCache) (Object) this.getChunkManager().getPointOfInterestStorage()).unbound$flushPhysical();
    }

    @Override public void unbound$purgePhysicalCache() {
        dev.kyoki.unbound.frame.EntityStorageCache.purge((ServerWorld)(Object)this);
        ((PhysicalCache) (Object) this.structureLocator).unbound$purgePhysicalCache();
        ((PhysicalCache) (Object) this.raidManager).unbound$purgePhysicalCache();
        ((PhysicalCache) (Object) this.getChunkManager().getPointOfInterestStorage()).unbound$purgePhysicalCache();
        ((PhysicalCache) (Object) this.getChunkManager()).unbound$purgePhysicalCache();
    }
    @org.spongepowered.asm.mixin.injection.Inject(method = "tickChunk", at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void unbound$recordSimulation(net.minecraft.world.chunk.WorldChunk chunk, int randomTickSpeed,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        dev.kyoki.unbound.simulation.SimulationCatchUp.simulated((ServerWorld)(Object)this, chunk, randomTickSpeed);
    }

}
