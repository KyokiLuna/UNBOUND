package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PointOfInterestCaches;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.poi.PointOfInterestStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Native POI preload and propagated village distances share the physical cache lifecycle. */
@Mixin(PointOfInterestStorage.class)
abstract class PointOfInterestStorageMixin implements PointOfInterestCaches.Access {
    @Shadow @Final private LongSet preloadedChunks;
    @Shadow @Final @Mutable private PointOfInterestStorage.PointOfInterestDistanceTracker pointOfInterestDistanceTracker;
    @Shadow protected abstract void onLoad(long section);

    @Override public void unbound$resetPoiDerived() {
        this.preloadedChunks.clear();
        // A new native tracker also discards its inherited pending queue, pending levels and flags.
        this.pointOfInterestDistanceTracker = ((PointOfInterestStorage)(Object)this).new PointOfInterestDistanceTracker();
    }

    @Override public boolean unbound$preloaded(long chunk) { return preloadedChunks.contains(chunk); }
    @Override public void unbound$completedPreload(long chunk) { preloadedChunks.add(chunk); }
    @Override public void unbound$indexPoiSection(long section) { this.onLoad(section); }
}
