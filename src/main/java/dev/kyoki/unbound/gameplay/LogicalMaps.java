package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import net.minecraft.registry.RegistryKey;
import net.minecraft.item.map.MapState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Native maps retain their fixed logical chart; vanilla samples only the currently addressable local slice. */
public final class LogicalMaps {
    private LogicalMaps() { }

    /** Recheck the actual held ID and frame for every edit, including after a slot or world change. */
    public static Integer heldId(PlayerEntity player) {
        for (var stack : player.getHandItems()) if (stack.isOf(Items.FILLED_MAP)) return FilledMapItem.getMapId(stack);
        return null;
    }

    public static MapState editable(ServerPlayerEntity player, int id) {
        ServerWorld world = player.getServerWorld();
        if (!Integer.valueOf(id).equals(heldId(player)) || !RebaseEngine.isUnbound(world)
                || RebaseEngine.of(world.getServer()).busy(world)) return null;
        MapState map = FilledMapItem.getMapState(id, world);
        if (map == null || map.locked || map.dimension != world.getRegistryKey()) return null;
        LogicalMap chart = (LogicalMap)map;
        if (!chart.unbound$active() || chart.unbound$center() == null) return null;
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        return chart.unbound$altitude().project(chart.unbound$center().y().absoluteBlock(), frame.originYBlocks(),
                world.getBottomY(), world.getTopY()) ? map : null;
    }

    public static boolean setHeight(ServerPlayerEntity player, int id, int next) {
        MapState map = editable(player, id);
        if (map == null) return false;
        ServerWorld world = player.getServerWorld();
        LogicalMap chart = (LogicalMap)map;
        boolean follow = next == MapAltitude.TRACK;
        if (follow) next = holderY(player, map);
        var layer = chart.unbound$altitude();
        if (!layer.accepts(next, world.getBottomY(), world.getTopY())) return false;
        return layer.select(map, next, follow);
    }

    public static int holderY(ServerPlayerEntity player, MapState map) {
        var world = player.getServerWorld();
        var layer = ((LogicalMap)map).unbound$altitude();
        return layer.holderHeight(player.getBlockY(), world.getBottomY(), world.getTopY());
    }

    public static boolean canSample(World world, Entity holder, MapState map) {
        LogicalMap chart = (LogicalMap)map;
        if (!chart.unbound$active()) return false;
        if (!(world instanceof ServerWorld server)) return true;
        if (world.getRegistryKey() != map.dimension) return false;
        if (!RebaseEngine.isUnbound(server)) return chart.unbound$center() == null;
        if (chart.unbound$center() == null) return false;
        var frame = RebaseEngine.of(server.getServer()).frameOf(server).state();
        var layer = chart.unbound$altitude();
        if (!layer.project(chart.unbound$center().y().absoluteBlock(), frame.originYBlocks(),
                world.getBottomY(), world.getTopY())) return false;
        if (!layer.tracking() || !(holder instanceof ServerPlayerEntity player)) return true;
        int next = holderY(player, map);
        return layer.accepts(next, world.getBottomY(), world.getTopY()) && layer.select(map, next, true);
    }

    /** Only addIcon's native Nether-rotation comparison uses this view; stored dimension keys stay exact. */
    public static RegistryKey<World> iconDimension(RegistryKey<World> dimension) {
        return PortalTravel.NETHER.equals(dimension) ? World.NETHER : dimension;
    }

    /** Native MapState.fromNbt runs without a World; the owning ServerWorld supplies it on return. */
    public static void loaded(ServerWorld owner,MapState map){if(map!=null){((LogicalMap)map).unbound$owner(owner.getServer());LogicalMapMarkers.owner(map,owner.getServer());}}

    public static void created(ServerWorld owner, MapState map) {
        ServerWorld world = owner.getServer().getWorld(map.dimension);
        if (world == null || !RebaseEngine.isUnbound(world)) return;
        LogicalMap logical = (LogicalMap)map;
        logical.unbound$owner(owner.getServer());
        LogicalMapMarkers.owner(map, owner.getServer());
        if (logical.unbound$center() == null) logical.unbound$center(GameplayAnchors.position(world, new BlockPos(map.centerX, 0, map.centerZ)));
    }

    public static MapState project(ServerWorld world, MapState map) {
        if (map == null) return null;
        ServerWorld chartWorld = world.getServer().getWorld(map.dimension);
        if (!RebaseEngine.isUnbound(chartWorld)) return map;
        LogicalMap logical = (LogicalMap)map;
        logical.unbound$owner(world.getServer());
        LogicalMapMarkers.owner(map, world.getServer());
        if (logical.unbound$center() == null) created(world, map);
        if (logical.unbound$center() == null) return map;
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
