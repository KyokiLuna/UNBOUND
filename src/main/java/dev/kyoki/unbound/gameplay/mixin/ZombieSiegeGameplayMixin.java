package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalSiegeAnchors;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.ZombieSiegeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Preserve native siege state/counters while its exact start is outside the active frame. */
@Mixin(ZombieSiegeManager.class)
public abstract class ZombieSiegeGameplayMixin implements LogicalSiegeAnchors.Access {
    @Shadow private boolean spawned;
    @Shadow private int startX, startY, startZ;
    @Unique private final LogicalSiegeAnchors.State unbound$siegeAnchors = new LogicalSiegeAnchors.State();
    @Unique private boolean unbound$admitted;
    @Override public LogicalSiegeAnchors.State unbound$siegeAnchors() { return unbound$siegeAnchors; }
    @Override public boolean unbound$siegeStarted() { return spawned; }
    @Override public BlockPos unbound$siegeStart() { return new BlockPos(startX, startY, startZ); }
    @Override public void unbound$siegeStart(BlockPos start) { startX = start.getX(); startY = start.getY(); startZ = start.getZ(); }
    @Inject(method = "spawn(Lnet/minecraft/server/world/ServerWorld;ZZ)I", at = @At("HEAD"), cancellable = true)
    private void unbound$prepare(ServerWorld world, boolean monsters, boolean animals, CallbackInfoReturnable<Integer> cir) {
        unbound$admitted = LogicalSiegeAnchors.prepare(this, world);
        if (!unbound$admitted) cir.setReturnValue(0);
    }
    @Inject(method = "spawn(Lnet/minecraft/server/world/ServerWorld;ZZ)I", at = @At("RETURN"))
    private void unbound$capture(ServerWorld world, boolean monsters, boolean animals, CallbackInfoReturnable<Integer> cir) {
        if (unbound$admitted) LogicalSiegeAnchors.updated(this, world);
    }
}
