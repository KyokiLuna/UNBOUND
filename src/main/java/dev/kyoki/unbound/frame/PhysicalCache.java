package dev.kyoki.unbound.frame;

/** Implemented (via mixin) by vanilla objects that cache or buffer state keyed by physical position beyond a chunk's own lifetime. */
public interface PhysicalCache {
    /** Write out anything buffered for storage and wait for it, so the storage holds the complete picture in the current frame. */
    default void unbound$flushPhysical() { }

    /** Drop everything cached by physical position. Callers must have flushed first. */
    void unbound$purgePhysicalCache();
}
