package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.GameplayPosition;
import net.minecraft.server.MinecraftServer;

/** Exact chart identity carried by a native MapState. */
public interface LogicalMap {
    MapAltitude unbound$altitude();
    GameplayPosition unbound$center();
    void unbound$center(GameplayPosition center);
    boolean unbound$active();
    void unbound$project(int centerX, int centerZ, boolean active);
    MinecraftServer unbound$owner();
    void unbound$owner(MinecraftServer server);
    byte[] unbound$storedCenter();
    void unbound$storedCenter(byte[] descriptor);
}
