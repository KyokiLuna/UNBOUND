package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import java.util.Arrays;
import java.util.WeakHashMap;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalDirection;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Exact compass targets survive frame changes; unloaded or remote lodestones are never declared missing. */
public final class LogicalCompasses {
    public static final String TARGET = "unbound_compass_target";
    public static final String LODESTONE = "unbound_lodestone";
    public static final String DIRECTION_SPACE="unbound_compass_space",DIRECTION_X="unbound_compass_dx",DIRECTION_Z="unbound_compass_dz";
    private record SpawnTarget(GameplayPosition position,byte[] bytes) { }
    private static final java.util.Map<ServerWorld,SpawnTarget> SPAWN_TARGETS=new WeakHashMap<>();
    private LogicalCompasses() { }

    public static void bind(World world, BlockPos pos, NbtCompound nbt) {
        if (!(world instanceof ServerWorld server) || !RebaseEngine.isUnbound(world.getRegistryKey())) return;
        byte[] exact = GameplayAnchors.encode(server.getServer(),GameplayAnchors.position(server, pos));
        nbt.putByteArray(LODESTONE, exact);
        nbt.putByteArray(TARGET, exact);
    }

    /** Returns true only when logical handling replaces native physical lodestone validation. */
    public static boolean tick(ItemStack stack, World world, Entity entity) {
        if (!(world instanceof ServerWorld server) || !RebaseEngine.isUnbound(world.getRegistryKey())) return false;
        NbtCompound nbt = stack.getOrCreateNbt();
        if (!nbt.contains(LODESTONE, NbtElement.BYTE_ARRAY_TYPE)) {
            // Preserve vanilla lodestones until they have a trustworthy logical capture.
            if (nbt.contains("LodestoneDimension")) return false;
            var target=GameplayAnchors.worldSpawn(server).position();
            SpawnTarget cached=SPAWN_TARGETS.get(server);
            if(cached==null||cached.position()!=target){cached=new SpawnTarget(target,GameplayAnchors.encode(server.getServer(),target));SPAWN_TARGETS.put(server,cached);}
            putIfChanged(nbt,TARGET,cached.bytes());direction(server,entity,target,nbt);
            return false;
        }
        byte[] stored=nbt.getByteArray(LODESTONE);
        var target = GameplayAnchors.decode(server.getServer(),stored);
        putIfChanged(nbt,TARGET,stored);direction(server,entity,target,nbt);
        if (!target.space().value().equals(world.getRegistryKey().getValue().toString())) return true;
        var frame = RebaseEngine.of(server.getServer()).frameOf(server).state();
        try {
            var local = target.project(frame.origin().sectorX(), frame.ySector(), frame.origin().sectorZ());
            BlockPos pos = BlockPos.ofFloored(local.x(), local.y(), local.z());
            nbt.put("LodestonePos", NbtHelper.fromBlockPos(pos));
            if ((!nbt.contains("LodestoneTracked") || nbt.getBoolean("LodestoneTracked")) && server.isChunkLoaded(pos)
                    && !server.getBlockState(pos).isOf(Blocks.LODESTONE)) {
                nbt.remove("LodestonePos"); nbt.remove(LODESTONE); nbt.remove(TARGET);nbt.remove(DIRECTION_SPACE);nbt.remove(DIRECTION_X);nbt.remove(DIRECTION_Z);
            }
        } catch (IllegalArgumentException remote) { /* Retain exact identity until its chunk is addressable and loaded. */ }
        return true;
    }

    private static void putIfChanged(NbtCompound nbt, String key, byte[] bytes) {
        if (!Arrays.equals(nbt.getByteArray(key), bytes)) nbt.putByteArray(key, bytes);
    }
    private static void direction(ServerWorld world,Entity entity,GameplayPosition target,NbtCompound nbt) {
        nbt.putString(DIRECTION_SPACE,target.space().value());
        if(!target.space().value().equals(world.getRegistryKey().getValue().toString())){nbt.remove(DIRECTION_X);nbt.remove(DIRECTION_Z);return;}
        var frame=RebaseEngine.of(world.getServer()).frameOf(world).state();
        var from=GameplayPosition.capture(frame.space(),frame.origin().sectorX(),frame.ySector(),frame.origin().sectorZ(),entity.getX(),entity.getY(),entity.getZ());
        var direction=LogicalDirection.toBlockCenter(from,target);
        nbt.putDouble(DIRECTION_X,direction.x());nbt.putDouble(DIRECTION_Z,direction.z());
    }
}
