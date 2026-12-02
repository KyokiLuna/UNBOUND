package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalWorldSpawn;
import dev.kyoki.unbound.gameplay.SkyIslandSpawning;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Position;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A remote logical spawn creates no mob-exclusion zone around its inexact native login placeholder. */
@Mixin(SpawnHelper.class)
public abstract class SpawnHelperGameplayMixin {
    @Inject(method = "getRandomPosInChunkSection", at = @At("HEAD"), cancellable = true)
    private static void unbound$sampleReachableIsland(World world, WorldChunk chunk, CallbackInfoReturnable<BlockPos> cir) {
        var position = SkyIslandSpawning.pick(world, chunk);
        if (position != null) cir.setReturnValue(position);
    }

    @Redirect(method = "isAcceptableSpawnPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos;isWithinDistance(Lnet/minecraft/util/math/Position;D)Z"))
    private static boolean unbound$exactSpawnDistance(BlockPos nativeSpawn, Position position, double distance,
            ServerWorld world, Chunk chunk, BlockPos.Mutable candidate, double squaredDistance) {
        return LogicalWorldSpawn.handles(world) ? LogicalWorldSpawn.isNear(world, position, distance)
                : nativeSpawn.isWithinDistance(position, distance);
    }
}
