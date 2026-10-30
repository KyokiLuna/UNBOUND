package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.GameplayPosition;

/** Exact chart identity carried by a native MapState. */
public interface LogicalMap {
    GameplayPosition unbound$center();
    void unbound$center(GameplayPosition center);
    boolean unbound$active();
    void unbound$project(int centerX, int centerZ, boolean active);
}
