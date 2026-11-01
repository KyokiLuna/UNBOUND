package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.LogicalSlimeSpawning;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.WorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SlimeEntity.class)
public abstract class RuntimeSlimeSpawnMixin {
    @Inject(method = "canSpawn", at = @At("HEAD"), cancellable = true)
    private static void unbound$captureSlime(EntityType<SlimeEntity> type, WorldAccess world, SpawnReason reason, BlockPos pos, Random random,
            CallbackInfoReturnable<Boolean> result) {
        Boolean captured = LogicalSlimeSpawning.intercept(type, world, reason, pos, random);
        if (captured != null) result.setReturnValue(captured);
    }

    @Redirect(method = "canSpawn", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockPos;getY()I"), require = 3, expect = 3)
    private static int unbound$logicalHeight(BlockPos pos, EntityType<SlimeEntity> type, WorldAccess world, SpawnReason reason, BlockPos original, Random random) {
        return LogicalSlimeSpawning.height(world, pos);
    }

    @Redirect(method = "canSpawn", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/random/ChunkRandom;getSlimeRandom(IIJJ)Lnet/minecraft/util/math/random/Random;"))
    private static Random unbound$logicalChunk(int x, int z, long seed, long scrambler,
            EntityType<SlimeEntity> type, WorldAccess world, SpawnReason reason, BlockPos pos, Random random) {
        return LogicalSlimeSpawning.random(world, x, z, seed, scrambler);
    }
}
