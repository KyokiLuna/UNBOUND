package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Optional;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.storage.SerializingRegionBasedStorage;
import net.minecraft.world.storage.StorageIoWorker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** POI storage keeps every section it ever loaded, keyed by physical position, even after the chunk unloads. A rebase must drop them. */
@Mixin(SerializingRegionBasedStorage.class)
public abstract class SerializingRegionBasedStorageMixin implements PhysicalCache {
    @Shadow @Final private Long2ObjectMap<Optional<Object>> loadedElements;
    @Shadow @Final private LongLinkedOpenHashSet unsavedElements;
    @Shadow @Final private StorageIoWorker worker;
    @Shadow public abstract void saveChunk(ChunkPos pos);

    @Override public void unbound$flushPhysical() {
        LongArrayList pending = new LongArrayList(this.unsavedElements);
        for (long section : pending) this.saveChunk(ChunkSectionPos.from(section).toChunkPos());
        this.worker.completeAll(true).join();
    }

    @Override public void unbound$purgePhysicalCache() {
        this.loadedElements.clear();
        this.unsavedElements.clear();
        dev.kyoki.unbound.frame.PointOfInterestCaches.purgeDerived(this);
    }
}
