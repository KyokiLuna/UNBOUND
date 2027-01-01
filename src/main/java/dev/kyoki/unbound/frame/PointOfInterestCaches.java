package dev.kyoki.unbound.frame;

import it.unimi.dsi.fastutil.longs.LongIterable;
import net.minecraft.world.poi.PointOfInterestStorage;

/** Derived POI indexes follow their physical records, never the lifetime of their native owner. */
public final class PointOfInterestCaches {
    private PointOfInterestCaches() { }

    /** Implemented only by the native POI owner; the other region-backed stores have no POI indexes. */
    public interface Access {
        void unbound$resetPoiDerived();
        boolean unbound$preloaded(long chunk);
        void unbound$completedPreload(long chunk);
        void unbound$indexPoiSection(long section);
    }

    public static void purgeDerived(Object storage) {
        if (storage instanceof Access access) access.unbound$resetPoiDerived();
    }

    /**
     * Future live translation can reindex records after moving their physical section keys.
     * Call on the server thread with every retained loaded section; native tick/query drains propagation.
     */
    public static void reindexLoadedSections(PointOfInterestStorage storage, LongIterable sections) {
        if (!(storage instanceof Access access)) throw new IllegalStateException("Native POI cache hook is missing");
        access.unbound$resetPoiDerived();
        for (long section : sections) access.unbound$indexPoiSection(section);
    }
}
