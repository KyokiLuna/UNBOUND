package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import java.util.Arrays;
import java.util.WeakHashMap;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalDirection;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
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
            var local = frame.project(target);
            BlockPos pos = BlockPos.ofFloored(local.x(), local.y(), local.z());
            nbt.put("LodestonePos", NbtHelper.fromBlockPos(pos));
            if ((!nbt.contains("LodestoneTracked") || nbt.getBoolean("LodestoneTracked")) && server.isChunkLoaded(pos)
                    && !server.getBlockState(pos).isOf(Blocks.LODESTONE)) {
                nbt.remove("LodestonePos"); nbt.remove(LODESTONE); nbt.remove(TARGET);nbt.remove(DIRECTION_SPACE);nbt.remove(DIRECTION_X);nbt.remove(DIRECTION_Z);
            }
        } catch (IllegalArgumentException remote) { /* Retain exact identity until its chunk is addressable and loaded. */ }
        return true;
    }

    /** Recovery compasses belong to the viewing player, not to the item's last physical GlobalPos. */
    public static void tickRecovery(ItemStack stack, World world, Entity entity) {
        if (!stack.isOf(Items.RECOVERY_COMPASS) || !(world instanceof ServerWorld server)) return;
        GameplayPosition target = entity instanceof ServerPlayerEntity player ? GameplayAnchors.lastDeath(player) : null;
        if (!RebaseEngine.isUnbound(world.getRegistryKey()) || target == null) {
            if (stack.hasNbt()) clearDirection(stack.getNbt());
            return;
        }
        direction(server, entity, target, stack.getOrCreateNbt());
    }

    /** The exact target stays server-side; native client interpolation sees only a bounded direction. */
    public static GlobalPos directionalTarget(World world, ItemStack stack, Entity entity) {
        if (!hasDirection(stack)) return null;
        NbtCompound nbt = stack.getNbt();
        if (!nbt.getString(DIRECTION_SPACE).equals(world.getRegistryKey().getValue().toString())
                || !nbt.contains(DIRECTION_X, NbtElement.DOUBLE_TYPE) || !nbt.contains(DIRECTION_Z, NbtElement.DOUBLE_TYPE)) return null;
        double dx = nbt.getDouble(DIRECTION_X), dz = nbt.getDouble(DIRECTION_Z);
        if (!Double.isFinite(dx) || !Double.isFinite(dz) || Math.abs(dx) > 1 || Math.abs(dz) > 1) return null;
        return GlobalPos.create(world.getRegistryKey(), BlockPos.ofFloored(entity.getX() + dx * 4096,
                entity.getY(), entity.getZ() + dz * 4096));
    }

    public static boolean hasDirection(ItemStack stack) {
        return stack.hasNbt() && stack.getNbt().contains(DIRECTION_SPACE, NbtElement.STRING_TYPE);
    }

    private static void clearDirection(NbtCompound nbt) {
        nbt.remove(DIRECTION_SPACE); nbt.remove(DIRECTION_X); nbt.remove(DIRECTION_Z);
    }

    private static void putIfChanged(NbtCompound nbt, String key, byte[] bytes) {
        if (!Arrays.equals(nbt.getByteArray(key), bytes)) nbt.putByteArray(key, bytes);
    }
    private static void direction(ServerWorld world,Entity entity,GameplayPosition target,NbtCompound nbt) {
        nbt.putString(DIRECTION_SPACE,target.space().value());
        if(!target.space().value().equals(world.getRegistryKey().getValue().toString())){nbt.remove(DIRECTION_X);nbt.remove(DIRECTION_Z);return;}
        var frame=RebaseEngine.of(world.getServer()).frameOf(world).state();
        var from=frame.capture(entity.getX(),entity.getY(),entity.getZ());
        var direction=LogicalDirection.toBlockCenter(from,target);
        nbt.putDouble(DIRECTION_X,direction.x());nbt.putDouble(DIRECTION_Z,direction.z());
    }
}
