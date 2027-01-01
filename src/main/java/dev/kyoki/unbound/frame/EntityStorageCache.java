package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.gameplay.EntityTransit;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.entity.EntityTrackingStatus;
import net.minecraft.world.storage.EntityChunkDataAccess;

/** Clears native entity absence knowledge only after old-frame entity IO has drained. */
public final class EntityStorageCache {
    private EntityStorageCache() { }
    public interface Tracking {
        long[] unbound$trackedColumns();
    }

    // ChunkHolder queues promotions but applies demotions synchronously. Once
    // the parked world has no holders or queued chunk work, no column should
    // still be tracked. Use native transitions so pending reads, passenger
    // saves and removal callbacks still complete in the old frame.
    static int retireTracking(ServerEntityManager<?> manager, boolean idle) {
        if (!idle) return 0;
        long[] columns = ((Tracking)manager).unbound$trackedColumns();
        for (long pos : columns) manager.updateTrackingStatus(new ChunkPos(pos), EntityTrackingStatus.HIDDEN);
        return columns.length;
    }

    static boolean hasTracking(ServerWorld world) {
        return ((Tracking)((ServerEntityAccess)world).unbound$entityManager()).unbound$trackedColumns().length != 0;
    }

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
