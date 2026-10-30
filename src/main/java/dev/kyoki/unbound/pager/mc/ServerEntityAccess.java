package dev.kyoki.unbound.pager.mc;

import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerEntityManager;

/** Shared bridge implemented by the existing server-world physical-cache hook. */
public interface ServerEntityAccess {
    ServerEntityManager<Entity> unbound$entityManager();
}
