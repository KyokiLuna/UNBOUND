package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import net.minecraft.registry.RegistryKey;
import net.minecraft.item.map.MapState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Native maps retain their fixed logical chart; vanilla samples only the currently addressable local slice. */
public final class LogicalMaps {
    private LogicalMaps() { }

    /** Only addIcon's native Nether-rotation comparison uses this view; stored dimension keys stay exact. */
    public static RegistryKey<World> iconDimension(RegistryKey<World> dimension) {
        return PortalTravel.NETHER.equals(dimension) ? World.NETHER : dimension;
    }

    /** Native MapState.fromNbt runs without a World; the owning ServerWorld supplies it on return. */
    public static void loaded(ServerWorld owner,MapState map){if(map!=null){((LogicalMap)map).unbound$owner(owner.getServer());LogicalMapMarkers.owner(map,owner.getServer());}}

    public static void created(ServerWorld owner, MapState map) {
        ServerWorld world = owner.getServer().getWorld(map.dimension);
        if (world == null || !RebaseEngine.isUnbound(world.getRegistryKey())) return;
        LogicalMap logical = (LogicalMap)map;
        logical.unbound$owner(owner.getServer());
        LogicalMapMarkers.owner(map, owner.getServer());
        if (logical.unbound$center() == null) logical.unbound$center(GameplayAnchors.position(world, new BlockPos(map.centerX, 0, map.centerZ)));
    }

    public static MapState project(ServerWorld world, MapState map) {
        if (map == null || !RebaseEngine.isUnbound(map.dimension)) return map;
        LogicalMap logical = (LogicalMap)map;
        logical.unbound$owner(world.getServer());
        LogicalMapMarkers.owner(map, world.getServer());
        if (logical.unbound$center() == null) created(world, map);
        ServerWorld chartWorld = world.getServer().getWorld(map.dimension);
        if (chartWorld == null || logical.unbound$center() == null) return map;
        if (LogicalMapMarkers.frozen(map)) { logical.unbound$project(map.centerX, map.centerZ, false); return map; }
        var frame = RebaseEngine.of(world.getServer()).frameOf(chartWorld).state();
        try {
            var at = logical.unbound$center();
            var center = frame.origin().toPhysical(new dev.kyoki.unbound.spatial.LogicalPosition(at.space(), at.x(), 0, at.z()));
            logical.unbound$project((int)center.x(), (int)center.z(), LogicalMapMarkers.project(chartWorld, map, frame));
        } catch (IllegalArgumentException outOfFrame) { logical.unbound$project(map.centerX, map.centerZ, false); }
        return map;
    }
}
