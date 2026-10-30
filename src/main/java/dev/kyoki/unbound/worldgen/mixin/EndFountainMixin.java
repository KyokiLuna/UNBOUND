package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BedrockPolicy;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Retains native fountain discovery and the complete native crystal-driven respawn lifecycle. */
@Mixin(EnderDragonFight.class)
public abstract class EndFountainMixin {
    @Shadow @Final private ServerWorld world;

    @ModifyArg(method = "<init>(Lnet/minecraft/server/world/ServerWorld;JLnet/minecraft/entity/boss/dragon/EnderDragonFight$Data;Lnet/minecraft/util/math/BlockPos;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/predicate/block/BlockPredicate;make(Lnet/minecraft/block/Block;)Lnet/minecraft/predicate/block/BlockPredicate;"), index = 0, require = 1, expect = 1)
    private Block unbound$breakableFountainPattern(Block ordinary) {
        return BedrockPolicy.fountainBlock(world, ordinary);
    }

    @Redirect(method = {"generateEndPortal", "respawnDragon(Ljava/util/List;)V"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/block/BlockState;isOf(Lnet/minecraft/block/Block;)Z"), require = 3, expect = 3)
    private boolean unbound$breakableFountainLifecycle(BlockState state, Block ordinary) {
        return BedrockPolicy.fountainMatches(world, state, ordinary);
    }
}
