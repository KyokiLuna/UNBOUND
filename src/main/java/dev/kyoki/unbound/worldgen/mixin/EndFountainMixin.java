package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.BedrockPolicy;
import dev.kyoki.unbound.worldgen.FountainSearch;
import java.util.function.Predicate;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.pattern.BlockPattern;
import net.minecraft.block.pattern.CachedBlockPosition;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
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

    @WrapOperation(method = "<init>(Lnet/minecraft/server/world/ServerWorld;JLnet/minecraft/entity/boss/dragon/EnderDragonFight$Data;Lnet/minecraft/util/math/BlockPos;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/pattern/CachedBlockPosition;matchesBlockState(Ljava/util/function/Predicate;)Ljava/util/function/Predicate;"),
            require = 1, expect = 1)
    private Predicate<CachedBlockPosition> unbound$trackFountainRule(Predicate<BlockState> material,
            Operation<Predicate<CachedBlockPosition>> original) {
        return FountainSearch.bind(material, original.call(material));
    }

    @WrapOperation(method = "findEndPortal", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/block/pattern/BlockPattern;searchAround(Lnet/minecraft/world/WorldView;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/pattern/BlockPattern$Result;"),
            require = 1, expect = 1)
    private BlockPattern.Result unbound$verticalSearch(BlockPattern pattern, WorldView view, BlockPos pos,
            Operation<BlockPattern.Result> original) {
        if (view == world && !FountainSearch.mayMatch(world, pattern, pos)) return null;
        return original.call(pattern, view, pos);
    }

    @Redirect(method = {"generateEndPortal", "respawnDragon(Ljava/util/List;)V"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/block/BlockState;isOf(Lnet/minecraft/block/Block;)Z"), require = 3, expect = 3)
    private boolean unbound$breakableFountainLifecycle(BlockState state, Block ordinary) {
        return BedrockPolicy.fountainMatches(world, state, ordinary);
    }
}
