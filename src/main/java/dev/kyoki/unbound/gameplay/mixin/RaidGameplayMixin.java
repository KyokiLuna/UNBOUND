package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalRaidAnchors;
import java.util.Optional;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.raid.Raid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native raid state/counters/sets remain native; hooks only bind and project registered absolute slots. */
@Mixin(Raid.class)
public abstract class RaidGameplayMixin implements LogicalRaidAnchors.Access {
    @Shadow @Final private ServerWorld world;
    @Shadow private BlockPos center;
    @Shadow private Optional<BlockPos> preCalculatedRavagerSpawnLocation;
    @Shadow @Final private ServerBossBar bar;
    @Unique private final LogicalRaidAnchors.State unbound$raidAnchors = new LogicalRaidAnchors.State();
    @Override public LogicalRaidAnchors.State unbound$raidAnchors() { return unbound$raidAnchors; }
    @Override public ServerWorld unbound$raidWorld() { return world; }
    @Override public BlockPos unbound$raidCenter() { return center; }
    @Override public void unbound$raidCenter(BlockPos position) { center = position; }
    @Override public Optional<BlockPos> unbound$raidSpawn() { return preCalculatedRavagerSpawnLocation; }
    @Override public void unbound$raidSpawn(Optional<BlockPos> position) { preCalculatedRavagerSpawnLocation = position; }
    @Override public boolean unbound$raidVisible() { return bar.isVisible(); }
    @Override public void unbound$raidVisible(boolean visible) { bar.setVisible(visible); }

    @Inject(method = "<init>(ILnet/minecraft/server/world/ServerWorld;Lnet/minecraft/util/math/BlockPos;)V", at = @At("TAIL"))
    private void unbound$created(int id, ServerWorld world, BlockPos position, CallbackInfo ci) { LogicalRaidAnchors.created(this); }
    @Inject(method = "<init>(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/nbt/NbtCompound;)V", at = @At("TAIL"))
    private void unbound$loaded(ServerWorld world, NbtCompound saved, CallbackInfo ci) { LogicalRaidAnchors.loaded(this, saved); }
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void unbound$projectTick(CallbackInfo ci) { if (!LogicalRaidAnchors.prepare(this)) ci.cancel(); }
    @Inject(method = "tick", at = @At("RETURN"))
    private void unbound$captureNativeUpdates(CallbackInfo ci) { LogicalRaidAnchors.updated(this); }
    @Inject(method = "getCenter", at = @At("HEAD"))
    private void unbound$projectCenter(CallbackInfoReturnable<BlockPos> cir) { LogicalRaidAnchors.prepare(this); }
    @Inject(method = "isActive", at = @At("HEAD"), cancellable = true)
    private void unbound$inactiveOutsideOwner(CallbackInfoReturnable<Boolean> cir) { if (!LogicalRaidAnchors.prepare(this)) cir.setReturnValue(false); }
    @Inject(method = "writeNbt", at = @At("RETURN"))
    private void unbound$saveOwner(NbtCompound saved, CallbackInfoReturnable<NbtCompound> cir) { LogicalRaidAnchors.write(this, cir.getReturnValue()); }
}
