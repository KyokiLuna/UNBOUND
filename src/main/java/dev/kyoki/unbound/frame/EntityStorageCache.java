package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.gameplay.EntityTransit;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.storage.EntityChunkDataAccess;

/** Clears native entity absence knowledge only after old-frame entity IO has drained. */
public final class EntityStorageCache {
    private EntityStorageCache() { }

    @SuppressWarnings("unchecked")
    public static void purge(ServerWorld world) {
        var manager=((ServerEntityAccess)world).unbound$entityManager();
        var storage=((EntityTransit.Storage<Entity>)(Object)manager).unbound$transitStorage();
        // ServerWorld:227 constructs one data access for its entire lifetime. Its final
        // emptyChunks set (EntityChunkDataAccess:40,52-59,90-112) describes physical slots,
        // so an empty source slot says nothing about that slot in the newly committed frame.
        if(storage instanceof EntityChunkDataAccess nativeAccess)nativeAccess.emptyChunks.clear();
    }
}
