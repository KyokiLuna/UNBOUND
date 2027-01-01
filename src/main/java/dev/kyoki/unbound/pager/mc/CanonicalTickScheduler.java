package dev.kyoki.unbound.pager.mc;

/** Small attachment used only for saved canonical tick metadata. */
public interface CanonicalTickScheduler<T> {
    boolean unbound$hasAssignedTicks();
    void unbound$canonicalTicks(CanonicalTickMetadata.Saved<T> saved);
    CanonicalTickMetadata.Saved<T> unbound$canonicalTicks();
}
