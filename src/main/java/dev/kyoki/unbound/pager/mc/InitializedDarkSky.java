package dev.kyoki.unbound.pager.mc;

import net.minecraft.world.chunk.ChunkNibbleArray;

/**
 * An explicitly initialized zero SKY layer outside the source domain.
 * The native uniform zero representation is also a sentinel for missing
 * data. Keep the initialized flags for column enabling, packets and saves,
 * while letting native set/asByteArray allocate private bytes on demand.
 */
public final class InitializedDarkSky extends ChunkNibbleArray {
    private boolean explicit = true;

    /** Only the untouched representation guarantees zero without inspecting mutable bytes. */
    public boolean isCompactDark() {
        return explicit && bytes == null;
    }

    @Override public boolean isUninitialized() {
        return !explicit && super.isUninitialized();
    }

    @Override public boolean isUninitialized(int value) {
        return !explicit && super.isUninitialized(value);
    }

    @Override public boolean isArrayUninitialized() {
        return !explicit && super.isArrayUninitialized();
    }

    @Override public ChunkNibbleArray copy() {
        return isCompactDark() ? new InitializedDarkSky() : super.copy();
    }

    @Override public void clear(int value) {
        super.clear(value);
        explicit = false;
    }
}
