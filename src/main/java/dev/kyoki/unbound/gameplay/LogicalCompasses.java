package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import java.util.Arrays;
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
    private LogicalCompasses() { }

    public static void bind(World world, BlockPos pos, NbtCompound nbt) {
        if (!(world instanceof ServerWorld server) || !RebaseEngine.isUnbound(world.getRegistryKey())) return;
        byte[] exact = GameplayAnchors.encode(GameplayAnchors.position(server, pos));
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
            putIfChanged(nbt, TARGET, GameplayAnchors.encode(GameplayAnchors.worldSpawn(server).position()));
            return false;
        }
        var target = GameplayAnchors.decode(nbt.getByteArray(LODESTONE));
        putIfChanged(nbt, TARGET, GameplayAnchors.encode(target));
        if (!target.space().value().equals(world.getRegistryKey().getValue().toString())) return true;
        var frame = RebaseEngine.of(server.getServer()).frameOf(server).state();
        try {
            var local = target.project(frame.origin().sectorX(), frame.ySector(), frame.origin().sectorZ());
            BlockPos pos = BlockPos.ofFloored(local.x(), local.y(), local.z());
            nbt.put("LodestonePos", NbtHelper.fromBlockPos(pos));
            if ((!nbt.contains("LodestoneTracked") || nbt.getBoolean("LodestoneTracked")) && server.isChunkLoaded(pos)
                    && !server.getBlockState(pos).isOf(Blocks.LODESTONE)) {
                nbt.remove("LodestonePos"); nbt.remove(LODESTONE); nbt.remove(TARGET);
            }
        } catch (IllegalArgumentException remote) { /* Retain exact identity until its chunk is addressable and loaded. */ }
        return true;
    }

    private static void putIfChanged(NbtCompound nbt, String key, byte[] bytes) {
        if (!Arrays.equals(nbt.getByteArray(key), bytes)) nbt.putByteArray(key, bytes);
    }
}
